package com.uobkh.workflowplatform.acceptance;

import com.uobkh.workflowplatform.workflowdefinition.application.DependencyPublicationWorker;
import java.time.Duration;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

final class DependencyPublicationTestSupport {
    private DependencyPublicationTestSupport() { }

    static void drain(DependencyPublicationWorker worker, JdbcClient jdbc) {
        // Post-commit wakeups can hold a lease while the test processes other available work.
        await("Dependency publication work to settle")
                .pollInSameThread()
                .pollDelay(Duration.ZERO)
                .pollInterval(Duration.ofMillis(50))
                .atMost(Duration.ofSeconds(30))
                .untilAsserted(() -> {
                    worker.processPublications();
                    var unfinished = jdbc.sql("""
                            SELECT id,dependency_kind,dependency_id,published_version,cursor_id,
                                   available_at,locked_until,lease_token
                            FROM application.workflow_dependency_publication
                            WHERE completed=FALSE ORDER BY created_at,id
                            """)
                            .query().listOfRows();
                    assertThat(unfinished).as("Unfinished publication work (including leases/retry times)").isEmpty();
                });
    }
}
