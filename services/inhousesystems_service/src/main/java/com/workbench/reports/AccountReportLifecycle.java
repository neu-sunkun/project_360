package com.workbench.reports;

/** Reconstruct the account membership immediately before and after each audited operation. */
public final class AccountReportLifecycle {
  private AccountReportLifecycle() {}

  public static String classification(String auditEvents, String liveAccounts) {
    return """
        WITH report_events AS MATERIALIZED (%s),
        operation_deltas AS (
          SELECT account_number, operation_id, min(event_at) AS event_at,
            sum(CASE action WHEN 'CREATE' THEN 1 WHEN 'DELETE' THEN -1 ELSE 0 END) AS delta
          FROM report_events GROUP BY account_number, operation_id
        ),
        live_accounts AS (%s),
        operation_balances AS (
          SELECT d.*, coalesce(l.records, 0) - coalesce(sum(d.delta) OVER (
            PARTITION BY d.account_number ORDER BY d.event_at, d.operation_id
            ROWS BETWEEN 1 FOLLOWING AND UNBOUNDED FOLLOWING), 0) AS after_count
          FROM operation_deltas d LEFT JOIN live_accounts l USING (account_number)
        ),
        classified_events AS (
          SELECT e.audit_id, CASE
            WHEN b.after_count > 0 AND b.after_count = b.delta THEN 'CREATE'
            WHEN b.after_count = 0 AND b.delta < 0 THEN 'DELETE'
            WHEN b.after_count > 0 AND b.after_count > b.delta THEN 'UPDATE'
          END AS report_action
          FROM report_events e JOIN operation_balances b USING (account_number, operation_id)
        )
        """.formatted(auditEvents, liveAccounts);
  }
}
