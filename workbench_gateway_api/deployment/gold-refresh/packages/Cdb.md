# CDB processing and Third Party CSV

Deploy after Gold can publish the current SUBS8 and checkpoint contracts. This package owns the CDB batch, Third Party CSV definition, query, formatting and S3 delivery.

1. Follow the SQL runbook in `database/cdb/daily-processing`. The CDB batch and Third Party CSV now classify accounts using Gold `customer_category_code`.
   - In **gold**, apply `000_gold_read_contract.sql` before updating CDB. It adds the source column to the read view.
   - In **cdb**, use `001_install.sql` followed by `007_third_party_outbound.sql` for a fresh install. For an existing install, ensure the `007` export functions are installed and then apply `008_customer_category.sql` to update both the batch and the export.
   - Verify `customer_category_code` is readable through `gold.dim_account` and `cdb_daily.gold_accounts` as `cdb_batch_role`. Check the CDB checkpoint and preview with the database owner. Set up the dedicated CDB IRSA role and approved delivery location using the supplied S3 policy.
   - Apply `009_recover_missed.sql` before using Daily Processing recovery. It records the results of missed-window recovery separately from the normal checkpoint.
2. Build the CDB image from the extracted ZIP root, publish it, and record its digest.

   ```powershell
   docker build -t YOUR_REGISTRY/cdb-processing:YOUR_VERSION ./image
   ```

3. In `workbench_backend/deployment/gold-refresh`, copy the settings example to `settings.local.json`. Set the same EKS namespace as Gold, the CDB image digest, CDB IRSA role, bucket and separate Secret references. The Secrets contain `CDB_PROCESSING_DATABASE_URL` for `cdb_batch_runner` in `cdb` and `GOLD_PUBLICATION_DATABASE_URL` for the Gold metadata reader. Use `?sslmode=verify-full&sslrootcert=/etc/database-ca/ca-bundle.pem` in the URIs and the standard CA ConfigMap.

   ```powershell
   ./Render.ps1 -Component Cdb -SettingsPath ./settings.local.json -OutputPath ./jobs.rendered.json
   kubectl --context $ctx -n $ns apply --dry-run=server -f ./jobs.rendered.json
   kubectl --context $ctx -n $ns apply -f ./jobs.rendered.json
   ```

4. Keep the CDB CronJob suspended. Use the Gold package to add `-DispatchCdb`, retaining the other approved flags. The Gold coordinator waits for the Gold worker to reach `Complete` and verifies its checkpoint before creating CDB. Verify the CDB batch, the `outbound/CDB/ThirdParty_AllClients_YYYYMMDD.csv` file and its S3 receipt. If PDPA is enabled on Gold, the coordinator waits for this entire CDB Job to complete. Applying this CDB package clears the older CDB-side Job permissions.
