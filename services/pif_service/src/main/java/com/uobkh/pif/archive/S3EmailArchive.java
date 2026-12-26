package com.uobkh.pif.archive;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ChecksumMode;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.ServerSideEncryption;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;

@Component
@ConditionalOnProperty(prefix = "pif.email-archive", name = "enabled", havingValue = "true")
public class S3EmailArchive {
    private final S3Client s3;
    private final EmailArchiveProperties settings;

    public S3EmailArchive(S3Client s3, EmailArchiveProperties settings) { this.s3 = s3; this.settings = settings; }

    public EmailArchiveRepository.Target target(byte[] raw) {
        String hash = HexFormat.of().formatHex(digest(raw));
        return new EmailArchiveRepository.Target(settings.bucket(), settings.prefix() + "/" + hash + ".eml", hash, raw.length);
    }

    /** The archive is immutable by key; a retry verifies the existing object rather than overwriting it. */
    public String store(EmailArchiveRepository.Target target, byte[] raw) {
        byte[] hash = digest(raw);
        if (target.bytes() != raw.length || !target.sha256().equals(HexFormat.of().formatHex(hash)))
            throw new IntegrityException();
        String checksum = Base64.getEncoder().encodeToString(hash);
        var put = PutObjectRequest.builder().bucket(target.bucket()).key(target.key())
                .contentType("message/rfc822").contentLength((long) raw.length)
                .checksumSHA256(checksum).ifNoneMatch("*")
                .metadata(Map.of("sha256", target.sha256()));
        if (!settings.expectedBucketOwner().isBlank()) put.expectedBucketOwner(settings.expectedBucketOwner());
        if (!settings.kmsKeyId().isBlank()) put.serverSideEncryption(ServerSideEncryption.AWS_KMS).ssekmsKeyId(settings.kmsKeyId());
        String version = null;
        try {
            version = s3.putObject(put.build(), RequestBody.fromBytes(raw)).versionId();
        } catch (S3Exception conflict) {
            if (conflict.statusCode() != 412) throw conflict;
        }
        var head = HeadObjectRequest.builder().bucket(target.bucket()).key(target.key()).checksumMode(ChecksumMode.ENABLED);
        if (version != null && !version.isBlank()) head.versionId(version);
        if (!settings.expectedBucketOwner().isBlank()) head.expectedBucketOwner(settings.expectedBucketOwner());
        var stored = s3.headObject(head.build());
        if (stored.contentLength() == null || stored.contentLength() != raw.length || !checksum.equals(stored.checksumSHA256()))
            throw new IntegrityException();
        return stored.versionId();
    }

    private static byte[] digest(byte[] raw) {
        try { return MessageDigest.getInstance("SHA-256").digest(raw); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    public static class IntegrityException extends RuntimeException {
        IntegrityException() { super("EMAIL_ARCHIVE_INTEGRITY_FAILED"); }
    }
}
