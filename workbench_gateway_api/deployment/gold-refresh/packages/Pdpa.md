# PDPA processing

Deploy after the Gold coordinator can start CDB from a completed Gold worker and CDB has verified that publication. This package owns the PDPA batch and its read-only CDB reference setup.

1. Follow the PDPA SQL runbook under `database/pdpa/daily-processing`. Apply the CDB reference views, provision the read-only CDB mapping, and have the database owner verify the preview and cutoff before enabling the procedure. Apply `006_recover_missed.sql` before using Daily Processing recovery.
2. Build the PDPA image from the extracted ZIP root, publish it, and record its digest.

   ```powershell
   docker build -t YOUR_REGISTRY/pdpa-processing:YOUR_VERSION ./image
   ```

3. In `workbench_backend/deployment/gold-refresh`, copy the settings example to `settings.local.json`. Set the same EKS namespace as Gold and CDB, the PDPA image digest and separate Secret references. The Secrets contain `PDPA_PROCESSING_DATABASE_URL` for `pdpa_batch_runner` in `inhousesystems` and `GOLD_PUBLICATION_DATABASE_URL` for the Gold metadata reader. Use `?sslmode=verify-full&sslrootcert=/etc/database-ca/ca-bundle.pem` in the URIs and the standard CA ConfigMap.

   ```powershell
   ./Render.ps1 -Component Pdpa -SettingsPath ./settings.local.json -OutputPath ./jobs.rendered.json
   kubectl --context $ctx -n $ns apply --dry-run=server -f ./jobs.rendered.json
   kubectl --context $ctx -n $ns apply -f ./jobs.rendered.json
   ```

4. Keep the PDPA CronJob suspended. Use the **Gold** package to enable `-DispatchPdpa` together with `-DispatchCdb`. The coordinator waits for the CDB Job to reach `Complete`, including CSV delivery, then checks the exact Gold publication again before creating PDPA. Verify the PDPA Job, matching committed CDB checkpoint, PDPA batch and CARS audit outcomes.
