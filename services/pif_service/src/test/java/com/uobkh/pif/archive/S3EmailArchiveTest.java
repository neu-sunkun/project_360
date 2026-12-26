package com.uobkh.pif.archive;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class S3EmailArchiveTest {
    static EmailArchiveProperties settings(boolean retain) {
        return new EmailArchiveProperties(true, "synthetic-pif-archive", "ap-southeast-1", "uat/pif/inbound",
                "123456789012", "arn:aws:kms:ap-southeast-1:123456789012:key/synthetic", retain, 5,
                Duration.ofMinutes(2), Duration.ofMinutes(1), Duration.ofSeconds(20));
    }

    private final byte[] raw = "From: synthetic@example.com\r\nSubject: Synthetic order\r\n\r\nOrder body".getBytes(StandardCharsets.UTF_8);
    private final S3Client s3 = mock(S3Client.class);
    private final S3EmailArchive archive = new S3EmailArchive(s3, settings(true));

    @Test void uploadsExactMimeWithConditionalWriteKmsChecksumAndVersionVerification() {
        var target = archive.target(raw);
        var checksum = checksum(target);
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn(PutObjectResponse.builder().versionId("version-1").build());
        when(s3.headObject(any(HeadObjectRequest.class))).thenReturn(HeadObjectResponse.builder()
                .contentLength((long) raw.length).checksumSHA256(checksum).versionId("version-1").build());
        assertThat(archive.store(target, raw)).isEqualTo("version-1");
        var request = ArgumentCaptor.forClass(PutObjectRequest.class);
        var body = ArgumentCaptor.forClass(RequestBody.class);
        verify(s3).putObject(request.capture(), body.capture());
        assertThat(request.getValue().key()).startsWith("uat/pif/inbound/").endsWith(".eml").doesNotContain("example.com");
        assertThat(request.getValue().ifNoneMatch()).isEqualTo("*");
        assertThat(request.getValue().checksumSHA256()).isEqualTo(checksum);
        assertThat(request.getValue().expectedBucketOwner()).isEqualTo("123456789012");
        assertThat(request.getValue().serverSideEncryption()).isEqualTo(ServerSideEncryption.AWS_KMS);
        assertThat(request.getValue().contentType()).isEqualTo("message/rfc822");
        assertThatCode(() -> assertThat(body.getValue().contentStreamProvider().newStream().readAllBytes()).isEqualTo(raw))
                .doesNotThrowAnyException();
        verify(s3).headObject(argThat((HeadObjectRequest head) -> "version-1".equals(head.versionId())
                && head.checksumMode() == ChecksumMode.ENABLED));
    }

    @Test void retryVerifiesExistingObjectInsteadOfOverwriting() {
        var target = archive.target(raw);
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(S3Exception.builder().statusCode(412).build());
        when(s3.headObject(any(HeadObjectRequest.class))).thenReturn(HeadObjectResponse.builder()
                .contentLength((long) raw.length).checksumSHA256(checksum(target)).versionId("existing").build());
        assertThat(archive.store(target, raw)).isEqualTo("existing");
    }

    @Test void refusesAnExistingObjectWithWrongChecksum() {
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(S3Exception.builder().statusCode(412).build());
        when(s3.headObject(any(HeadObjectRequest.class))).thenReturn(HeadObjectResponse.builder()
                .contentLength((long) raw.length).checksumSHA256("wrong").build());
        assertThatThrownBy(() -> archive.store(archive.target(raw), raw)).isInstanceOf(S3EmailArchive.IntegrityException.class);
    }

    @Test void accessDeniedIsNotTreatedAsAnAlreadyStoredArchive() {
        when(s3.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(S3Exception.builder().statusCode(403).build());
        assertThatThrownBy(() -> archive.store(archive.target(raw), raw)).isInstanceOf(S3Exception.class);
        verify(s3, never()).headObject(any(HeadObjectRequest.class));
    }

    @Test void rejectsAChangedStagingCopyBeforeCallingS3() {
        var target = archive.target(raw);
        assertThatThrownBy(() -> archive.store(target, "different".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(S3EmailArchive.IntegrityException.class);
        verifyNoInteractions(s3);
    }

    @Test void enabledArchiveRequiresDestinationAndSafeWorkerTimings() {
        assertThatCode(() -> settings(true).validate()).doesNotThrowAnyException();
        var invalid = new EmailArchiveProperties(true, "", "", "pif/inbound", "", "", true, 5,
                Duration.ofMinutes(2), Duration.ofMinutes(1), Duration.ofSeconds(20));
        assertThatThrownBy(invalid::validate).isInstanceOf(IllegalArgumentException.class);
    }

    private static String checksum(EmailArchiveRepository.Target target) {
        return Base64.getEncoder().encodeToString(HexFormat.of().parseHex(target.sha256()));
    }
}
