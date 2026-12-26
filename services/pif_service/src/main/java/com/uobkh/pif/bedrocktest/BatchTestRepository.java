package com.uobkh.pif.bedrocktest;

import com.uobkh.pif.extraction.Instructions;
import com.uobkh.pif.extraction.ModelExtractor;
import com.uobkh.pif.extraction.ModelFields;
import com.uobkh.pif.extraction.Reasoning;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The batch test's runs and their emails ({@code V2__batch_test.sql}). */
@Repository
public class BatchTestRepository {
    private static final TypeReference<List<ModelExtractor.Client>> CLIENTS = new TypeReference<>() { };
    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() { };
    // Counts per run; "flagged" is a finished email with at least one client missing a field, and "not orders" one
    // the model answered with an empty array.
    private static final String RUN_COLUMNS = """
            r.id, r.file_name, r.uploaded_by, r.uploaded_at, r.model, r.region, r.prompt, r.contract, r.thinking, r.effort,
            count(e.id) AS total,
            count(e.id) FILTER (WHERE e.status IN ('PENDING', 'RUNNING')) AS waiting,
            count(e.id) FILTER (WHERE e.status = 'DONE') AS done,
            count(e.id) FILTER (WHERE e.status = 'FAILED') AS failed,
            count(e.id) FILTER (WHERE e.status = 'SKIPPED') AS skipped,
            count(e.id) FILTER (WHERE e.status = 'DONE' AND e.has_missing) AS flagged,
            count(e.id) FILTER (WHERE e.status = 'DONE' AND e.client_count = 0) AS not_orders,
            COALESCE(sum(e.input_tokens), 0) AS input_tokens,
            COALESCE(sum(e.output_tokens), 0) AS output_tokens,
            COALESCE(sum(e.cache_read_tokens), 0) AS cache_read_tokens,
            COALESCE(sum(e.cache_write_tokens), 0) AS cache_write_tokens
            """;
    // Each run with its emails, each email marked when any client in its reply has a missing field.
    private static final String RUNS_WITH_EMAILS = """
              FROM batch_test_run r
              LEFT JOIN (SELECT id, run_id, status, input_tokens, output_tokens, cache_read_tokens, cache_write_tokens,
                                COALESCE(jsonb_array_length(clients), 0) AS client_count,
                                EXISTS (SELECT 1 FROM jsonb_array_elements(COALESCE(clients, '[]'::jsonb)) c
                                         WHERE jsonb_array_length(c -> 'missing') > 0) AS has_missing
                           FROM batch_test_email) e ON e.run_id = r.id
            """;

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public BatchTestRepository(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * contract is null for runs from before contracts were kept: they used the built-in one of the time. thinking and
     * effort are null when left to the model (and on runs from before they were kept).
     */
    record Run(UUID id, String fileName, String uploadedBy, Instant uploadedAt, String model, String region,
               String prompt, String contract, String thinking, String effort, int total, int waiting, int done, int failed, int skipped, int flagged, int notOrders,
               long inputTokens, long outputTokens, long cacheReadTokens, long cacheWriteTokens) { }

    record EmailSummary(UUID id, int position, String fileName, String from, String subject, String status,
                        int clients, int missing, int warnings, int attachments, String errorCode) { }

    record EmailDetail(UUID id, UUID runId, int position, String fileName, String from, String subject,
                       Instant sentAt, String textBody, List<String> attachments, String status, int attempts,
                       List<ModelExtractor.Client> clients, List<String> warnings, String rawOutput,
                       Integer inputTokens, Integer outputTokens, Integer cacheReadTokens, Integer cacheWriteTokens,
                       Long elapsedMs, String errorCode, String errorMessage, Instant completedAt,
                       String htmlBody, ModelExtractor.SentRequest request) { }

    /** A claimed email with what its call needs; token identifies the claim that may store the result. */
    record Claim(UUID id, UUID token, String model, String region, String prompt, String contract, String thinking,
                 String effort, String subject, String textBody) { }

    /** A staged edit: contract null means the saved contract at upload. */
    record StagedPrompt(String prompt, String contract) { }

    /** The run and all its files in one transaction: the runner never sees half an upload. */
    @Transactional
    public void create(UUID runId, String fileName, String actor, Instant now, String model, String region,
                       String prompt, String contract, Reasoning reasoning, List<OrderArchive.Email> emails) {
        jdbc.sql("""
                INSERT INTO batch_test_run(id, file_name, uploaded_by, uploaded_at, model, region, prompt, contract,
                                           thinking, effort)
                VALUES (:id, :fileName, :actor, :now, :model, :region, :prompt, :contract, :thinking, :effort)
                """)
                .param("id", runId).param("fileName", fileName).param("actor", actor)
                .param("now", Timestamp.from(now)).param("model", model).param("region", region)
                .param("prompt", prompt).param("contract", contract)
                .param("thinking", reasoning.thinking()).param("effort", reasoning.effort())
                .update();
        int position = 0;
        for (OrderArchive.Email email : emails) {
            jdbc.sql("""
                    INSERT INTO batch_test_email(id, run_id, position, file_name, from_address, subject, sent_at,
                                                 text_body, html_body, attachments, status, error_message, completed_at)
                    VALUES (:id, :runId, :position, :fileName, :from, :subject, :sentAt, :body, :html,
                            CAST(:attachments AS JSONB), :status, :reason, :completedAt)
                    """)
                    .param("id", UUID.randomUUID()).param("runId", runId).param("position", position++)
                    .param("fileName", email.fileName()).param("from", email.from())
                    .param("subject", email.subject())
                    .param("sentAt", email.sentAt() == null ? null : Timestamp.from(email.sentAt()))
                    .param("body", email.textBody())
                    .param("html", email.htmlBody())
                    .param("attachments", json.writeValueAsString(email.attachments()))
                    .param("status", email.skipReason() == null ? "PENDING" : "SKIPPED")
                    .param("reason", email.skipReason())
                    .param("completedAt", email.skipReason() == null ? null : Timestamp.from(now))
                    .update();
        }
    }

    public List<Run> runs(int limit) {
        return jdbc.sql("SELECT " + RUN_COLUMNS + RUNS_WITH_EMAILS + """
                 GROUP BY r.id
                 ORDER BY r.uploaded_at DESC
                 LIMIT :limit
                """)
                .param("limit", limit)
                .query(BatchTestRepository::run)
                .list();
    }

    public Optional<Run> run(UUID id) {
        return jdbc.sql("SELECT " + RUN_COLUMNS + RUNS_WITH_EMAILS + """
                 WHERE r.id = :id
                 GROUP BY r.id
                """)
                .param("id", id)
                .query(BatchTestRepository::run)
                .optional();
    }

    public List<EmailSummary> emails(UUID runId) {
        return jdbc.sql("""
                SELECT e.id, e.position, e.file_name, e.from_address, e.subject, e.status, e.error_code,
                       COALESCE(jsonb_array_length(e.clients), 0) AS clients,
                       (SELECT COALESCE(sum(jsonb_array_length(c -> 'missing')), 0)
                          FROM jsonb_array_elements(COALESCE(e.clients, '[]'::jsonb)) c) AS missing,
                       COALESCE(jsonb_array_length(e.warnings), 0) AS warnings,
                       jsonb_array_length(e.attachments) AS attachments
                  FROM batch_test_email e
                 WHERE e.run_id = :runId
                 ORDER BY e.position
                """)
                .param("runId", runId)
                .query((rs, row) -> new EmailSummary(rs.getObject("id", UUID.class), rs.getInt("position"),
                        rs.getString("file_name"), rs.getString("from_address"), rs.getString("subject"),
                        rs.getString("status"), rs.getInt("clients"), rs.getInt("missing"), rs.getInt("warnings"),
                        rs.getInt("attachments"), rs.getString("error_code")))
                .list();
    }

    public Optional<EmailDetail> email(UUID id) {
        return jdbc.sql("SELECT * FROM batch_test_email WHERE id = :id")
                .param("id", id)
                .query((rs, row) -> new EmailDetail(rs.getObject("id", UUID.class), rs.getObject("run_id", UUID.class),
                        rs.getInt("position"), rs.getString("file_name"), rs.getString("from_address"),
                        rs.getString("subject"), instant(rs, "sent_at"), rs.getString("text_body"),
                        json.readValue(rs.getString("attachments"), STRINGS), rs.getString("status"),
                        rs.getInt("attempts"),
                        rs.getString("clients") == null ? null : json.readValue(rs.getString("clients"), CLIENTS),
                        rs.getString("warnings") == null ? null : json.readValue(rs.getString("warnings"), STRINGS),
                        rs.getString("raw_output"), rs.getObject("input_tokens", Integer.class),
                        rs.getObject("output_tokens", Integer.class), rs.getObject("cache_read_tokens", Integer.class),
                        rs.getObject("cache_write_tokens", Integer.class), rs.getObject("elapsed_ms", Long.class),
                        rs.getString("error_code"), rs.getString("error_message"), instant(rs, "completed_at"),
                        rs.getString("html_body"),
                        rs.getString("request") == null ? null
                                : json.readValue(rs.getString("request"), ModelExtractor.SentRequest.class)))
                .optional();
    }

    /**
     * Claims due emails, oldest run first, in one statement that commits on its own, so no lock is held while Bedrock
     * works. Safe on every replica at once. A RUNNING email whose lease passed is claimed again until it runs out of
     * attempts; then it is failed here.
     */
    @Transactional
    public List<Claim> claim(int limit, int maxAttempts, Instant now, Instant lockedUntil) {
        jdbc.sql("""
                UPDATE batch_test_email
                   SET status = 'FAILED', locked_until = NULL, claim_token = NULL, completed_at = :now,
                       error_code = 'ABANDONED',
                       error_message = 'The extraction was interrupted ' || attempts || ' times (service restarts).'
                 WHERE status = 'RUNNING' AND locked_until < :now AND attempts >= :maxAttempts
                """)
                .param("now", Timestamp.from(now)).param("maxAttempts", maxAttempts)
                .update();
        return jdbc.sql("""
                WITH due AS (
                    SELECT e.id FROM batch_test_email e JOIN batch_test_run r ON r.id = e.run_id
                     WHERE e.status = 'PENDING' OR (e.status = 'RUNNING' AND e.locked_until < :now)
                     ORDER BY r.uploaded_at, e.position
                     FOR UPDATE OF e SKIP LOCKED
                     LIMIT :limit
                )
                UPDATE batch_test_email e
                   SET status = 'RUNNING', attempts = e.attempts + 1, claim_token = gen_random_uuid(),
                       locked_until = :lockedUntil
                  FROM due, batch_test_run r
                 WHERE e.id = due.id AND r.id = e.run_id
                RETURNING e.id, e.claim_token, r.model, r.region, r.prompt, r.contract, r.thinking, r.effort, e.subject,
                          e.text_body
                """)
                .param("now", Timestamp.from(now)).param("lockedUntil", Timestamp.from(lockedUntil))
                .param("limit", limit)
                .query((rs, row) -> new Claim(rs.getObject("id", UUID.class), rs.getObject("claim_token", UUID.class),
                        rs.getString("model"), rs.getString("region"), rs.getString("prompt"), rs.getString("contract"),
                        rs.getString("thinking"), rs.getString("effort"), rs.getString("subject"),
                        rs.getString("text_body")))
                .list();
    }

    /** Stores the result only for the claim that is still current; false when another replica took it over. */
    public boolean complete(Claim claim, ModelExtractor.Result result, ModelExtractor.SentRequest request, long elapsedMs,
                            Instant now) {
        return jdbc.sql("""
                UPDATE batch_test_email
                   SET status = 'DONE', locked_until = NULL, completed_at = :now, clients = CAST(:clients AS JSONB),
                       warnings = CAST(:warnings AS JSONB), raw_output = :raw, input_tokens = :input,
                       output_tokens = :output, cache_read_tokens = :cacheRead, cache_write_tokens = :cacheWrite,
                       elapsed_ms = :elapsed, error_code = NULL, error_message = NULL,
                       request = CAST(:request AS JSONB)
                 WHERE id = :id AND status = 'RUNNING' AND claim_token = :token
                """)
                .param("id", claim.id()).param("token", claim.token()).param("now", Timestamp.from(now))
                .param("clients", json.writeValueAsString(result.clients()))
                .param("warnings", json.writeValueAsString(result.warnings()))
                .param("raw", result.rawOutput()).param("input", result.tokens().input())
                .param("output", result.tokens().output()).param("cacheRead", result.tokens().cacheRead())
                .param("cacheWrite", result.tokens().cacheWrite()).param("elapsed", elapsedMs)
                .param("request", request == null ? null : json.writeValueAsString(request))
                .update() == 1;
    }

    /** rawOutput is the model's reply when it was refused, else null; request is what was sent, if anything. */
    public boolean fail(Claim claim, String code, String message, String rawOutput, ModelExtractor.SentRequest request,
                        long elapsedMs, Instant now) {
        return jdbc.sql("""
                UPDATE batch_test_email
                   SET status = 'FAILED', locked_until = NULL, completed_at = :now, elapsed_ms = :elapsed,
                       error_code = :code, error_message = :message, raw_output = :raw,
                       request = CAST(:request AS JSONB)
                 WHERE id = :id AND status = 'RUNNING' AND claim_token = :token
                """)
                .param("id", claim.id()).param("token", claim.token()).param("now", Timestamp.from(now))
                .param("elapsed", elapsedMs).param("code", code)
                .param("message", message.length() <= 2000 ? message : message.substring(0, 2000))
                .param("raw", rawOutput).param("request", request == null ? null : json.writeValueAsString(request))
                .update() == 1;
    }

    /** Puts a run's failed emails back in the queue with fresh attempts; returns how many. */
    public int retryFailed(UUID runId) {
        return jdbc.sql("""
                UPDATE batch_test_email
                   SET status = 'PENDING', attempts = 0, claim_token = NULL, locked_until = NULL, completed_at = NULL,
                       error_code = NULL, error_message = NULL, elapsed_ms = NULL
                 WHERE run_id = :runId AND status = 'FAILED'
                """)
                .param("runId", runId)
                .update();
    }

    /** Deletes a run and its emails; an in-flight result for it then finds no row and is dropped. */
    public boolean delete(UUID runId) {
        return jdbc.sql("DELETE FROM batch_test_run WHERE id = :id").param("id", runId).update() == 1;
    }

    /** Stages an edited prompt for the actor's next upload, and prunes staged prompts older than a day. */
    @Transactional
    public void savePrompt(UUID id, String actor, Instant now, String prompt, String contract) {
        jdbc.sql("DELETE FROM batch_test_prompt WHERE created_at < :cutoff")
                .param("cutoff", Timestamp.from(now.minus(Duration.ofDays(1))))
                .update();
        jdbc.sql("""
                INSERT INTO batch_test_prompt(id, created_by, created_at, prompt, contract)
                VALUES (:id, :actor, :now, :prompt, :contract)
                """)
                .param("id", id).param("actor", actor).param("now", Timestamp.from(now)).param("prompt", prompt)
                .param("contract", contract)
                .update();
    }

    /** A prompt the same actor staged; empty when it is unknown, someone else's or pruned. */
    public Optional<StagedPrompt> prompt(UUID id, String actor) {
        return jdbc.sql("SELECT prompt, contract FROM batch_test_prompt WHERE id = :id AND created_by = :actor")
                .param("id", id).param("actor", actor)
                .query((rs, row) -> new StagedPrompt(rs.getString("prompt"), rs.getString("contract")))
                .optional();
    }

    private static Run run(ResultSet rs, int row) throws SQLException {
        return new Run(rs.getObject("id", UUID.class), rs.getString("file_name"), rs.getString("uploaded_by"),
                instant(rs, "uploaded_at"), rs.getString("model"), rs.getString("region"), rs.getString("prompt"),
                rs.getString("contract"), rs.getString("thinking"), rs.getString("effort"),
                rs.getInt("total"), rs.getInt("waiting"), rs.getInt("done"), rs.getInt("failed"),
                rs.getInt("skipped"), rs.getInt("flagged"), rs.getInt("not_orders"), rs.getLong("input_tokens"),
                rs.getLong("output_tokens"), rs.getLong("cache_read_tokens"), rs.getLong("cache_write_tokens"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
