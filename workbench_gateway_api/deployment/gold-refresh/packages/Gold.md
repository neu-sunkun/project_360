# Gold refresh

This package publishes Redshift data and its change history in the Gold database. It builds the Gold image and renders only the Gold CronJob. Start here before deploying any downstream package.

1. Back up the RDS Gold database and verify `app_meta.source_sync`, the change-history trigger and the existing database roles. Apply applicable SQL under `database/gold-delta`. If earlier SUBS8 mirrors exist, use `database/gold-client-sources/004_subs8_mirror_columns.sql` to add the current columns. The importer creates current tables when the mirrors are absent. Run `001_job_checkpoint.sql` after rendering the approved role prefix.
2. Confirm the Redshift credential can read the GOLD sources and the four Silver SUBS8 feeds. Build the Gold image from the extracted ZIP root and publish it to the approved registry.

   ```powershell
   docker build -t YOUR_REGISTRY/gold-refresh:YOUR_VERSION ./image
   ```

   The image includes kubectl v1.36.4. If the target EKS API server is outside the supported client skew, use `--build-arg KUBECTL_IMAGE=registry.k8s.io/kubectl:VERSION@sha256:DIGEST` with an approved compatible version. [Kubernetes version skew policy](https://kubernetes.io/releases/version-skew-policy/#kubectl)

3. In `workbench_backend/deployment/gold-refresh`, copy `settings.example.json` to `settings.local.json` and fill in the target namespace, Gold image digest, Gold Secret and CA ConfigMap. The Gold Secret keys are `CLIENT_DATA_ADMIN_URL`, `REDSHIFT_HOST`, `REDSHIFT_DATABASE`, `REDSHIFT_USERNAME` and `REDSHIFT_PASSWORD`. Use `?sslmode=verify-full&sslrootcert=/etc/database-ca/ca-bundle.pem` on the RDS URI and a trusted RDS/Redshift `ca-bundle.pem` in the ConfigMap.

   ```powershell
   $ctx='YOUR_VERIFIED_EKS_CONTEXT'
   $ns='YOUR_VERIFIED_NAMESPACE'
   ./Render.ps1 -Component Gold -SettingsPath ./settings.local.json -OutputPath ./jobs.rendered.json
   kubectl --context $ctx -n $ns apply --dry-run=server -f ./jobs.rendered.json
   kubectl --context $ctx -n $ns apply -f ./jobs.rendered.json
   $testJob='gold-refresh-check-'+(Get-Date -Format 'yyyyMMddHHmmss')
   kubectl --context $ctx -n $ns create job $testJob --from=cronjob/gold-daily-refresh
   kubectl --context $ctx -n $ns logs "job/$testJob" -c refresh --follow
   ```

4. The test publishes a real Gold snapshot. Verify the 11 source counts, Gold delta and publication checkpoint. Re-render and apply with `-EnableGoldSchedule` when ready. Only Gold runs on a timer, weekdays at 10 a.m. Singapore time.

When a downstream template is ready, fill in the dedicated `goldCoordinatorServiceAccountName` and `publicationReaderSecret`. The reader Secret contains only `GOLD_PUBLICATION_DATABASE_URL` for the metadata reader. Re-render this same Gold package with `-DispatchRws` or `-DispatchCdb`. Retain switches for previously enabled destinations and include `-EnableGoldSchedule` when the schedule should stay active.

With a downstream switch enabled, the scheduled Job runs a coordinator. It creates a separate Gold worker Job, waits for that exact Job with `kubectl wait --for=condition=Complete`, then reads the committed checkpoint and starts enabled children. The coordinator uses the read-only Secret, while the worker gets the Gold writer and Redshift Secret. Failed or timed-out workers prevent downstream creation. The `coordinator` container logs the worker name. Read the worker's `refresh` logs and find its children by `batch.workbench/gold-job=<worker-job-name>`. A retry of the same scheduled Job reuses its Gold worker and already-created children. Quiesce existing Jobs before applying the coordinated manifest.

After applying the current CDB and PDPA packages, add `-DispatchPdpa` alongside `-DispatchCdb` on the Gold renderer. The coordinator waits for the named CDB Job to finish, including its CSV delivery, and checks that the original Gold publication is still current before creating PDPA.
