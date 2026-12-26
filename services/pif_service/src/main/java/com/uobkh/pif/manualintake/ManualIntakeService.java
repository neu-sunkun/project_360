package com.uobkh.pif.manualintake;

import com.uobkh.pif.common.ApiException;
import com.uobkh.pif.intake.graph.GraphIntake;
import com.uobkh.pif.workflow.CaseStarter;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Feeds a manually supplied email (.eml MIME, or an Outlook .msg rebuilt as MIME with its original internet headers)
 * through the normal Graph intake gates and extraction queue, and records who uploaded it.
 */
@Service
public class ManualIntakeService {
    public static final int MAX_MIME_BYTES = 10 * 1024 * 1024;

    private final GraphIntake intake;
    private final ManualIntakeRepository emails;
    private final CaseStarter cases;

    public ManualIntakeService(GraphIntake intake, ManualIntakeRepository emails, CaseStarter cases) {
        this.intake = intake;
        this.emails = emails;
        this.cases = cases;
    }

    public ManualIntakeRepository.Status upload(byte[] mime, String actor) {
        if (mime == null || mime.length == 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "EMPTY_EMAIL", "The email upload is empty");
        }
        if (mime.length > MAX_MIME_BYTES) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "EMAIL_TOO_LARGE",
                    "The email upload exceeds the 10 MiB limit");
        }
        String messageId = "manual:" + sha256(mime);
        byte[] email = OutlookMsg.is(mime) ? OutlookMsg.toMime(mime) : mime;
        long id = intake.process(messageId, email, messageId);
        emails.recordUploader(id, actor);
        ManualIntakeRepository.Status status = emails.find(id).orElseThrow(() ->
                new IllegalStateException("The accepted email was not stored"));
        // The schema has no uploader column; retain only the gateway actor in logs, never addresses or content.
        org.slf4j.LoggerFactory.getLogger(ManualIntakeService.class).info(
                "Manual email {} uploaded by {}: {}{}", messageId, actor, status.outcome(),
                status.rejectionCode() == null ? "" : " (" + status.rejectionCode() + ")");
        return status;
    }

    public ManualIntakeRepository.Status status(long id) {
        return emails.find(id).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "EMAIL_NOT_FOUND", "Inbound email not found"));
    }

    public ManualIntakeRepository.Status retryCase(long id) {
        ManualIntakeRepository.Status status = status(id);
        if (status.orderId() == null) {
            throw new ApiException(HttpStatus.CONFLICT, "ORDER_NOT_READY", "The email has no order to open a case for");
        }
        cases.startFromMailbox(status.orderId());
        return status(status.inboundEmailId());
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
