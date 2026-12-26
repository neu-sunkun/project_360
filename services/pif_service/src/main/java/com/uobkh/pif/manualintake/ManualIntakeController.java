package com.uobkh.pif.manualintake;

import com.uobkh.pif.bedrocktest.BedrockTestProperties;
import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.common.GatewayAuthentication;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Manual .eml intake for the temporary pif-test module; it uses the same flag and RBAC roles as Bedrock test. */
@RestController
@RequestMapping("/api/pif-test/intake/emails")
public class ManualIntakeController {
    private final BedrockTestProperties settings;
    private final ManualIntakeService service;

    public ManualIntakeController(BedrockTestProperties settings, ManualIntakeService service) {
        this.settings = settings;
        this.service = service;
    }

    @PostMapping(consumes = {"message/rfc822", MediaType.APPLICATION_OCTET_STREAM_VALUE},
            produces = MediaType.APPLICATION_JSON_VALUE)
    public UploadResponse upload(@RequestBody byte[] mime, HttpServletRequest http,
                                 @RequestAttribute(GatewayAuthentication.ACTOR) String actor) {
        allow(http);
        ManualIntakeRepository.Status status;
        try {
            status = service.upload(mime, actor);
        } catch (com.uobkh.pif.intake.EmailParser.UnreadableEmailException unreadable) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_EMAIL", "The email could not be read");
        }
        return UploadResponse.from(status);
    }

    @GetMapping(path = "/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public StatusResponse status(@PathVariable long id, HttpServletRequest http) {
        allow(http);
        return StatusResponse.from(service.status(id));
    }

    /** Optional explicit retry; the normal order sweep also retries a case that failed to start. */
    @PostMapping(path = "/{id}/case", produces = MediaType.APPLICATION_JSON_VALUE)
    public StatusResponse retryCase(@PathVariable long id, HttpServletRequest http) {
        allow(http);
        return StatusResponse.from(service.retryCase(id));
    }

    private void allow(HttpServletRequest http) {
        if (!settings.enabled()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "BEDROCK_TEST_DISABLED", "The pif-test endpoint is off");
        }
        if (GatewayAuthentication.roles(http).stream().noneMatch(settings.allowedRoles()::contains)) {
            throw new ApiException(HttpStatus.FORBIDDEN, "BEDROCK_TEST_FORBIDDEN",
                    "The pif-test endpoint needs one of the roles " + settings.allowedRoles());
        }
    }

    public record UploadResponse(long inboundEmailId, String outcome, String rejectionCode, String rejectionReason) {
        static UploadResponse from(ManualIntakeRepository.Status status) {
            return new UploadResponse(status.inboundEmailId(), status.outcome(), status.rejectionCode(),
                    status.rejectionReason());
        }
    }

    public record StatusResponse(long inboundEmailId, String outcome, String rejectionCode, String rejectionReason,
                                 String extractionStatus, String extractionErrorCode, java.util.UUID orderId,
                                 String orderStatus, String caseNumber, String caseError) {
        static StatusResponse from(ManualIntakeRepository.Status status) {
            return new StatusResponse(status.inboundEmailId(), status.outcome(), status.rejectionCode(),
                    status.rejectionReason(), status.extractionStatus(), status.extractionErrorCode(), status.orderId(),
                    status.orderStatus(), status.caseNumber(), status.caseError());
        }
    }
}
