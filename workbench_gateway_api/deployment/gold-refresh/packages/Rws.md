# RWS processing and file delivery

Deploy after Gold can publish the current SUBS8 and checkpoint contracts. This package owns RWS SQL, UTRADE input and both RWS outbound files.

For an existing RWS deployment, the five-batch retention update needs only the [database migration](database/rws/daily-processing/026_gold_reference_retention.sql) in the RDS `inhousesystems` database. The database owner should take a backup, apply the migration, then follow the [retention instructions](database/rws/daily-processing/README.md#monitoring-and-retention) to prune existing reference rows outside the run window. The installed CronJob image can continue to run.

1. Review the RWS and SUBS8 owner runbooks in `database/rws/daily-processing`. Apply any missing Inhouse Systems foreign-table contracts, the RWS gate and file SQL. Apply `025_recover_missed.sql` before using Daily Processing recovery and `026_gold_reference_retention.sql` before enabling processing. Verify the RWS baseline and preview with the database owner. Provision the dedicated RWS IRSA role with the supplied S3 policy and the approved bucket.
2. Build the RWS image from the extracted ZIP root, publish it, and record its digest.

   ```powershell
   docker build -t YOUR_REGISTRY/rws-processing:YOUR_VERSION ./image
   ```

3. In `workbench_backend/deployment/gold-refresh`, copy the settings example to `settings.local.json`. Use the same EKS namespace as Gold, the RWS image digest, the RWS IRSA role and two separate Secret references. The Secrets contain `RWS_PROCESSING_DATABASE_URL` for `rws_batch_runner` in `inhousesystems` and `GOLD_PUBLICATION_DATABASE_URL` for the Gold metadata reader. Use `?sslmode=verify-full&sslrootcert=/etc/database-ca/ca-bundle.pem` in the URIs and the standard CA ConfigMap.

   ```powershell
   ./Render.ps1 -Component Rws -SettingsPath ./settings.local.json -OutputPath ./jobs.rendered.json
   kubectl --context $ctx -n $ns apply --dry-run=server -f ./jobs.rendered.json
   kubectl --context $ctx -n $ns apply -f ./jobs.rendered.json
   ```

4. Keep the RWS CronJob suspended. Use the Gold package to enable `-DispatchRws`, retaining any other approved flags. The Gold coordinator waits for the Gold worker to reach `Complete` and verifies its checkpoint before creating RWS. Check the RWS Job, database status and both S3 files and receipt for that publication.
