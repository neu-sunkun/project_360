package com.uobkh.pif.manualintake;

import com.uobkh.pif.bedrocktest.BedrockTestProperties;
import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GatewayAuthentication;
import com.uobkh.pif.intake.graph.GraphIntake;
import com.uobkh.pif.workflow.CaseStarter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ManualIntakeControllerTest {
    private static final UUID ORDER = UUID.fromString("01234567-89ab-cdef-0123-456789abcdef");
    private final ManualIntakeRepository.Status accepted = new ManualIntakeRepository.Status(41, "ACCEPTED", null,
            null, "PENDING", null, null, null, null, null);

    @Test
    void acceptedUploadReturnsInboundIdAndQueuesNormalIntake() {
        ManualIntakeService service = mock(ManualIntakeService.class);
        when(service.upload(any(), eq("tr.one"))).thenReturn(accepted);
        ManualIntakeController controller = controller(true, service);

        var response = controller.upload(eml("tr.one@example.com", "<one@example>"), superadmin(), "tr.one");

        assertThat(response).isEqualTo(new ManualIntakeController.UploadResponse(41, "ACCEPTED", null, null));
        verify(service).upload(any(), eq("tr.one"));
    }

    @Test
    void rejectedSenderReturnsCodeAndReason() {
        ManualIntakeService service = mock(ManualIntakeService.class);
        var rejected = new ManualIntakeRepository.Status(42, "REJECTED", "SENDER_NOT_REGISTERED",
                "The sender is not an active trading representative or EAM", null, null, null, null, null, null);
        when(service.upload(any(), eq("tr.one"))).thenReturn(rejected);

        var response = controller(true, service).upload(eml("unknown@example.com", "<two@example>"), superadmin(), "tr.one");

        assertThat(response.outcome()).isEqualTo("REJECTED");
        assertThat(response.rejectionCode()).isEqualTo("SENDER_NOT_REGISTERED");
        assertThat(response.rejectionReason()).contains("active trading representative");
    }

    @Test
    void unavailableDirectoryReturnsRetryableErrorWithoutExposingUpstreamDetails() throws Exception {
        ManualIntakeService service = mock(ManualIntakeService.class);
        when(service.upload(any(), eq("tr.one")))
                .thenThrow(new com.uobkh.pif.directory.Directory.Unavailable("mastersearch answered HTTP 401"));
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller(true, service))
                .setControllerAdvice(new com.uobkh.pif.common.GlobalExceptionHandler()).build();

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/pif-test/intake/emails")
                        .requestAttr(GatewayAuthentication.ACTOR, "tr.one")
                        .requestAttr(GatewayAuthentication.ROLES, List.of("superadmin"))
                        .contentType("message/rfc822").content(eml("tr.one@example.com", "<one@example>")))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status()
                        .isServiceUnavailable())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.code")
                        .value("DIRECTORY_UNAVAILABLE"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.message")
                        .value("A directory lookup is temporarily unavailable. Please retry."));
    }

    @Test
    void disabledFlagReturnsNotFoundAndMissingRoleReturnsForbidden() {
        ManualIntakeService service = mock(ManualIntakeService.class);
        assertThatThrownBy(() -> controller(false, service).status(1, superadmin()))
                .isInstanceOf(ApiException.class).satisfies(error ->
                        assertThat(((ApiException) error).status().value()).isEqualTo(404));
        MockHttpServletRequest noRole = new MockHttpServletRequest();
        noRole.setAttribute(GatewayAuthentication.ROLES, List.of("ta"));
        assertThatThrownBy(() -> controller(true, service).status(1, noRole))
                .isInstanceOf(ApiException.class).satisfies(error ->
                        assertThat(((ApiException) error).status().value()).isEqualTo(403));
    }

    @Test
    void statusContainsPipelineAndCaseFieldsButNoEmailContent() {
        ManualIntakeService service = mock(ManualIntakeService.class);
        var status = new ManualIntakeRepository.Status(43, "ACCEPTED", null, null, "FAILED", "EXTRACTION_NOT_JSON",
                ORDER, "RECEIVED", "PIF-123", "Case could not be created");
        when(service.status(43)).thenReturn(status);

        var response = controller(true, service).status(43, superadmin());

        assertThat(response).isEqualTo(new ManualIntakeController.StatusResponse(43, "ACCEPTED", null, null, "FAILED",
                "EXTRACTION_NOT_JSON", ORDER, "RECEIVED", "PIF-123", "Case could not be created"));
    }

    @Test
    void duplicateUploadUsesStableHashMessageId() {
        GraphIntake intake = mock(GraphIntake.class);
        ManualIntakeRepository repository = mock(ManualIntakeRepository.class);
        CaseStarter cases = mock(CaseStarter.class);
        byte[] bytes = eml("tr.one@example.com", "<same@example>");
        when(intake.process(any(String.class), any(), any(String.class))).thenReturn(44L);
        var existing = new ManualIntakeRepository.Status(44, "ACCEPTED", null, null, "PENDING", null, null, null,
                null, null);
        when(repository.find(44L)).thenReturn(java.util.Optional.of(existing));
        ManualIntakeService service = new ManualIntakeService(intake, repository, cases);

        service.upload(bytes, "tr.one");
        service.upload(bytes, "tr.one");

        var captor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(intake, org.mockito.Mockito.times(2)).process(captor.capture(), eq(bytes), captor.capture());
        assertThat(captor.getAllValues().get(0)).startsWith("manual:").isEqualTo(captor.getAllValues().get(1));
        assertThat(captor.getAllValues().get(2)).isEqualTo(captor.getAllValues().get(0));
    }

    private static ManualIntakeController controller(boolean enabled, ManualIntakeService service) {
        return new ManualIntakeController(new BedrockTestProperties(enabled, List.of("superadmin"),
                "tr.test@example.com", null), service);
    }

    private static MockHttpServletRequest superadmin() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(GatewayAuthentication.ROLES, List.of("superadmin"));
        return request;
    }

    private static byte[] eml(String from, String messageId) {
        return ("From: " + from + "\r\nTo: orders@example.com\r\nSubject: Order\r\nMessage-ID: " + messageId
                + "\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\nOrder body\r\n").getBytes();
    }
}
