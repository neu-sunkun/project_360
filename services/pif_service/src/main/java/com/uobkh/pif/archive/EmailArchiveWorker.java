package com.uobkh.pif.archive;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.time.Clock;

@Component
@ConditionalOnProperty(prefix = "pif.email-archive", name = "enabled", havingValue = "true")
public class EmailArchiveWorker {
    private static final Logger log = LoggerFactory.getLogger(EmailArchiveWorker.class);
    private final EmailArchiveRepository repository;
    private final S3EmailArchive archive;
    private final EmailArchiveProperties settings;
    private final Clock clock;

    public EmailArchiveWorker(EmailArchiveRepository repository, S3EmailArchive archive,
                              EmailArchiveProperties settings, Clock clock) {
        this.repository = repository; this.archive = archive; this.settings = settings; this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${pif.email-archive.poll-interval-ms:5000}")
    public void tick() {
        for (int i = 0; i < settings.batchSize(); i++) {
            var now = clock.instant();
            var next = repository.claim(now, now.plus(settings.lease()));
            if (next.isEmpty()) return;
            var claim = next.get();
            try {
                var target = claim.target() == null ? archive.target(claim.raw()) : claim.target();
                if (!repository.pin(claim, target)) continue;
                String version = archive.store(target, claim.raw());
                if (repository.complete(claim, target, version, settings.retainDatabaseCopy(), clock.instant()))
                    log.info("Inbound email {} archived", claim.id());
            } catch (RuntimeException failure) {
                String code = failure instanceof S3EmailArchive.IntegrityException ? "ARCHIVE_INTEGRITY_FAILED"
                        : failure instanceof S3Exception s3 ? "S3_HTTP_" + s3.statusCode() : "ARCHIVE_UNAVAILABLE";
                repository.retry(claim, clock.instant().plus(settings.retryDelay()), code);
                // Do not log SDK messages/stack traces: they can contain object URLs or request content.
                log.warn("Inbound email {} archive deferred: {}", claim.id(), code);
            }
        }
    }
}
