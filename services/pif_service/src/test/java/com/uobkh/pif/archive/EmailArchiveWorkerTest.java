package com.uobkh.pif.archive;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EmailArchiveWorkerTest {
    private final EmailArchiveRepository repository = mock(EmailArchiveRepository.class);
    private final S3EmailArchive archive = mock(S3EmailArchive.class);
    private final Instant now = Instant.parse("2026-11-12T00:00:00Z");
    private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);
    private final EmailArchiveRepository.Target target = new EmailArchiveRepository.Target("bucket", "key", "hash", 1);
    private final EmailArchiveRepository.Claim claim = new EmailArchiveRepository.Claim(1, UUID.randomUUID(), new byte[]{1}, null);

    @Test void s3FailureKeepsDatabaseCopyAndSchedulesRetry() {
        var settings = S3EmailArchiveTest.settings(false);
        when(repository.claim(any(), any())).thenReturn(Optional.of(claim), Optional.empty());
        when(archive.target(claim.raw())).thenReturn(target);
        when(repository.pin(claim, target)).thenReturn(true);
        when(archive.store(target, claim.raw())).thenThrow(new S3EmailArchive.IntegrityException());
        new EmailArchiveWorker(repository, archive, settings, clock).tick();
        verify(repository).retry(claim, now.plus(settings.retryDelay()), "ARCHIVE_INTEGRITY_FAILED");
        verify(repository, never()).complete(any(), any(), any(), anyBoolean(), any());
    }

    @Test void onlyCompletesAfterS3VerificationAndHonoursRetentionSetting() {
        when(repository.claim(any(), any())).thenReturn(Optional.of(claim), Optional.empty());
        when(archive.target(claim.raw())).thenReturn(target);
        when(repository.pin(claim, target)).thenReturn(true);
        when(archive.store(target, claim.raw())).thenReturn("version-1");
        new EmailArchiveWorker(repository, archive, S3EmailArchiveTest.settings(false), clock).tick();
        var ordered = inOrder(repository, archive);
        ordered.verify(repository).pin(claim, target);
        ordered.verify(archive).store(target, claim.raw());
        ordered.verify(repository).complete(claim, target, "version-1", false, now);
    }

    @Test void lostClaimNeverUploadsOrCompletes() {
        when(repository.claim(any(), any())).thenReturn(Optional.of(claim), Optional.empty());
        when(archive.target(claim.raw())).thenReturn(target);
        when(repository.pin(claim, target)).thenReturn(false);
        new EmailArchiveWorker(repository, archive, S3EmailArchiveTest.settings(true), clock).tick();
        verify(archive, never()).store(any(), any());
        verify(repository, never()).complete(any(), any(), any(), anyBoolean(), any());
    }
}
