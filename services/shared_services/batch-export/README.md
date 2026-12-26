# Server-side batch exports

The batch-export runner streams approved database queries to a local delivery directory. It runs as part of the owning system's scheduled job. The shared on-demand Export Service remains available for user downloads.

```text
node run.mjs DEFINITION YYYY-MM-DD OUTPUT_DIRECTORY STATE_DIRECTORY -- DATABASE_COMMAND [ARGS]
```

Point `DEFINITION` at the owning system's checked-in JSON file. It declares an export ID, a sibling query file, and an ordered list of file definitions. Each file specifies its stream key, filename, column count, and encoding (`utf8`, `ascii`, or `windows-1252`). Filenames can use `{YYYYMMDD}`. CSV files use CRLF and default to no header. Set `headers` to an ordered list of column names to include a header row. Receipts count data rows. Optionally force quotes on zero-based column indexes, or validate that the first column contains unique ascending keys matching a pattern.

The database command receives the query on stdin and emits one JSON value per line on stdout. Emit `{"snapshot":{...}}` first, then `{"start":"key"}`, row arrays, and `{"end":"key"}` for each file in order. Exit successfully only after finishing the snapshot. The system's query owns the transaction, selection rules, date handling, and projection. Its database identity should be limited to the needed read operations. Keep raw stdout out of process logs. RWS uses the local PostgreSQL client with Docker logging disabled for the export stream.

The runner validates the complete batch before publishing either file. The state directory is private to the job. It retains a prepared manifest, per-file publication receipts, and the completed publication receipt under the definition ID and processing date. Unfinished deliveries use the prepared bytes on retry. After successful delivery the runner removes its staged copies. Receipts include the source snapshot, final file names, counts and SHA-256 checksums. Back up or retain receipts according to the owning system's operational needs.

Run the local fixture tests with `node --test run.test.mjs` from this directory.
