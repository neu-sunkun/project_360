package com.uobkh.workflowplatform.notification;

import com.sun.net.httpserver.HttpServer;
import com.uobkh.workflowplatform.access.ServiceJwt;
import com.uobkh.workflowplatform.common.api.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class NotificationTemplateClientTest {
    static final String BASE = "https://notification.invalid";

    record Client(NotificationTemplateClient client, MockRestServiceServer server) { }

    static Client client() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        return new Client(new NotificationTemplateClient(BASE, builder.build()), server);
    }

    @Test void readsOnlyBoundedPublishedMetadataAndTreatsOutagesAsErrors() throws Exception {
        var path=new AtomicReference<String>();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/v1/templates/published-page",exchange->{
            path.set(exchange.getRequestURI().toString());
            byte[] body="[{\"key\":\"workflow.test\",\"latestVersion\":2,\"description\":null,\"updatedAt\":\"2026-10-29T00:00:00Z\"}]".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type","application/json");exchange.sendResponseHeaders(200,body.length);
            exchange.getResponseBody().write(body);exchange.close();
        });
        server.start();
        var client=new NotificationTemplateClient("http://127.0.0.1:"+server.getAddress().getPort());
        try{
            assertThat(client.publishedPage("test.after")).singleElement().satisfies(row->{assertThat(row.key()).isEqualTo("workflow.test");assertThat(row.latestVersion()).isEqualTo(2);});
            assertThat(path.get()).isEqualTo("/api/v1/templates/published-page?afterKey=test.after&size=100");
        }finally{server.stop(0);}
        assertThatThrownBy(()->client.publishedPage("")).isInstanceOf(ApiException.class);
    }

    @Test void jwtModeSendsNotificationTemplatesReadTokenOnAllTemplateReads() {
        var fixture = client();
        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        when(jwt.authorization("notification", "notification.templates.read")).thenReturn("Bearer template-token");
        ReflectionTestUtils.setField(fixture.client(), "serviceJwt", jwt);

        fixture.server().expect(requestTo(BASE + "/api/v1/templates"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(ServiceJwt.HEADER, "Bearer template-token"))
                .andExpect(headerDoesNotExist("Authorization"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        fixture.server().expect(requestTo(BASE + "/api/v1/templates/workflow.test/versions"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(ServiceJwt.HEADER, "Bearer template-token"))
                .andExpect(headerDoesNotExist("Authorization"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        fixture.server().expect(requestTo(BASE + "/api/v1/templates/published-page?afterKey=a&size=100"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(ServiceJwt.HEADER, "Bearer template-token"))
                .andExpect(headerDoesNotExist("Authorization"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertThat(fixture.client().list()).isEmpty();
        assertThat(fixture.client().versions("workflow.test")).isEmpty();
        assertThat(fixture.client().publishedPage("a")).isEmpty();
        fixture.server().verify();
        verify(jwt, times(3)).validatePeerTarget(URI.create(BASE));
        verify(jwt, times(3)).authorization("notification", "notification.templates.read");
    }

    @Test void sharedKeyModeSendsNoServiceAuthorizationHeader() {
        var fixture = client();
        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(false);
        ReflectionTestUtils.setField(fixture.client(), "serviceJwt", jwt);

        fixture.server().expect(requestTo(BASE + "/api/v1/templates"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(headerDoesNotExist(ServiceJwt.HEADER))
                .andExpect(headerDoesNotExist("Authorization"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertThat(fixture.client().list()).isEmpty();
        fixture.server().verify();
        verify(jwt, never()).validatePeerTarget(any());
        verify(jwt, never()).authorization(any(), any());
    }

    @Test void jwtModeTokenFailureFailsAsNotificationServiceUnavailableWithoutCallingNotification() {
        var fixture = client();
        var jwt = mock(ServiceJwt.class);
        when(jwt.enabled()).thenReturn(true);
        when(jwt.authorization("notification", "notification.templates.read"))
                .thenThrow(new IllegalStateException("Service token exchange unavailable"));
        ReflectionTestUtils.setField(fixture.client(), "serviceJwt", jwt);

        assertThatThrownBy(() -> fixture.client().list())
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                    assertThat(api.getCode()).isEqualTo("NOTIFICATION_SERVICE_UNAVAILABLE");
                });
        fixture.server().verify();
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
        // Startup stays fail-closed above; a request-time refusal maps to the same 502 as an outage.
        assertThatThrownBy(() -> fixture.client().list())
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));
        verify(jwt, never()).authorization(any(), any());
        fixture.server().verify();
    }
}
