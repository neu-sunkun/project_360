package com.uobkh.workflowplatform.notification;

import com.uobkh.workflowplatform.access.ServiceJwt;
import com.uobkh.workflowplatform.executionhistory.ExecutionContextResolver;
import com.uobkh.workflowplatform.executionhistory.ExecutionIncidentService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.sql.ResultSet;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class NotificationOutcomeClientTest {
    static final String BASE = "https://notification.invalid";

    record Client(NotificationOutcomeClient client, MockRestServiceServer server) { }

    static Client client() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        return new Client(new NotificationOutcomeClient(BASE, builder.build()), server);
    }

    @Test void jwtModeSendsNotificationOutcomesReadToken() {
        var fixture = client();
        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        when(jwt.authorization("notification", "notification.outcomes.read")).thenReturn("Bearer outcomes-token");
        ReflectionTestUtils.setField(fixture.client(), "serviceJwt", jwt);

        fixture.server().expect(requestTo(BASE + "/api/v1/notifications/outcomes"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(ServiceJwt.HEADER, "Bearer outcomes-token"))
                .andExpect(headerDoesNotExist("Authorization"))
                .andExpect(jsonPath("$.notificationIds[0]").value("workflow:1"))
                .andRespond(withSuccess("""
                        [{"notificationId":"workflow:1","status":"SENT","failed":false,"settled":true,"recoveryAction":null,"observation":"delivered"}]
                        """, MediaType.APPLICATION_JSON));

        var outcomes = fixture.client().get(List.of("workflow:1"));
        assertThat(outcomes).singleElement().satisfies(outcome -> {
            assertThat(outcome.notificationId()).isEqualTo("workflow:1");
            assertThat(outcome.status()).isEqualTo("SENT");
            assertThat(outcome.settled()).isTrue();
        });
        fixture.server().verify();
        verify(jwt).validatePeerTarget(URI.create(BASE));
        verify(jwt).authorization("notification", "notification.outcomes.read");
    }

    @Test void sharedKeyModeSendsNoServiceAuthorizationHeader() {
        var withoutJwt = client();
        withoutJwt.server().expect(requestTo(BASE + "/api/v1/notifications/outcomes"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(headerDoesNotExist(ServiceJwt.HEADER))
                .andExpect(headerDoesNotExist("Authorization"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        assertThat(withoutJwt.client().get(List.of("workflow:1"))).isEmpty();
        withoutJwt.server().verify();

        var disabledJwt = client();
        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(false);
        ReflectionTestUtils.setField(disabledJwt.client(), "serviceJwt", jwt);
        disabledJwt.server().expect(requestTo(BASE + "/api/v1/notifications/outcomes"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(headerDoesNotExist(ServiceJwt.HEADER))
                .andExpect(headerDoesNotExist("Authorization"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        assertThat(disabledJwt.client().get(List.of("workflow:2"))).isEmpty();
        disabledJwt.server().verify();
        verify(jwt, never()).validatePeerTarget(any());
        verify(jwt, never()).authorization(any(), any());
    }

    @Test void jwtModeTokenFailureLeavesReconcilerOnWarnAndRetryLaterPath() throws Exception {
        var fixture = client();
        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        when(jwt.authorization("notification", "notification.outcomes.read"))
                .thenThrow(new IllegalStateException("Service token exchange unavailable"));
        ReflectionTestUtils.setField(fixture.client(), "serviceJwt", jwt);

        assertThatThrownBy(() -> fixture.client().get(List.of("workflow:1")))
                .isInstanceOf(IllegalStateException.class);

        var jdbc = mock(JdbcTemplate.class);
        var contexts = mock(ExecutionContextResolver.class);
        var incidents = mock(ExecutionIncidentService.class);
        var transactions = mock(PlatformTransactionManager.class);
        UUID outboxId = UUID.randomUUID();
        ResultSet rs = mock(ResultSet.class);
        when(rs.getObject(1, UUID.class)).thenReturn(outboxId);
        when(rs.getString(2)).thenReturn("proc-1");
        when(jdbc.query(anyString(), ArgumentMatchers.<RowMapper<Object>>any())).thenAnswer(invocation -> {
            RowMapper<Object> mapper = invocation.getArgument(1);
            return List.of(mapper.mapRow(rs, 0));
        });

        var reconciler = new NotificationOutcomeReconciler(
                jdbc, fixture.client(), contexts, incidents, Clock.systemUTC(), transactions);

        assertThatCode(reconciler::reconcile).doesNotThrowAnyException();
        fixture.server().verify();
        verify(jdbc).query(anyString(), ArgumentMatchers.<RowMapper<Object>>any()); // the outbox read only; no status writes
        verifyNoMoreInteractions(jdbc);
        verifyNoInteractions(contexts, incidents, transactions);
    }

    @Test void jwtModeRejectsUnprotectedOriginBeforeMintingToken() {
        var fixture = client();
        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        doThrow(new IllegalStateException("Peer service authentication requires protected transport"))
                .when(jwt).validatePeerTarget(URI.create(BASE));
        ReflectionTestUtils.setField(fixture.client(), "serviceJwt", jwt);

        assertThatThrownBy(() -> fixture.client().validateTransport())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> fixture.client().get(List.of("workflow:1")))
                .isInstanceOf(IllegalStateException.class);
        verify(jwt, never()).authorization(any(), any());
        fixture.server().verify();
    }
}
