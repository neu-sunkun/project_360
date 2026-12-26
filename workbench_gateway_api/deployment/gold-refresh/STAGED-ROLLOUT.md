# Deploy the four EKS refresh packages in stages

Use the packages in this order. Each ZIP builds its own image from the `image` directory, with that stage's code and locked dependencies. Record each image's digest in its own settings. All four CronJobs use the same namespace and Gold publication checkpoint contract.

| Stage | What to apply | When to connect it |
| --- | --- | --- |
| 1. Gold | Gold owner SQL, then only `gold-daily-refresh` and its ServiceAccount and dispatch resources | Initially Gold imports on its own. Enable the weekday timer after validating the Gold publication. |
| 2. RWS | RWS owner SQL and S3 role, then only `inhousesystems-daily-processing` and its ServiceAccount | After validating the suspended RWS template, re-render **Gold only** with `-DispatchRws`. |
| 3. CDB | CDB owner SQL and S3 role, then the suspended `cdb-daily-processing` template and its ServiceAccount | After validating the CDB template, re-render **Gold only** with `-DispatchRws -DispatchCdb`. CDB processes and delivers its CSV during this stage. |
| 4. PDPA | PDPA owner SQL, then only `pdpa-daily-processing` and its ServiceAccount | After validating the PDPA template, re-render **Gold only** with `-DispatchRws -DispatchCdb -DispatchPdpa`. Gold waits for CDB to complete before creating PDPA. |

With RWS or CDB enabled, the Gold CronJob starts a coordinator Job. The coordinator creates a dedicated Gold worker and uses `kubectl wait` for the worker's `Complete` condition. It reads that worker's RDS checkpoint before creating children. With PDPA enabled, the coordinator waits for the exact CDB Job to reach `Complete`, including its outbound CSV delivery, then verifies the same current Gold checkpoint again before creating PDPA. Configure the Gold coordinator ServiceAccount and publication-reader Secret before enabling the first child. The Gold worker has its own ServiceAccount and writer credential.

## Apply one package

Extract each ZIP into its own directory. Start with that ZIP's `START-HERE.md`, and copy the package's `settings.example.json` to `settings.local.json` in the same directory. Use distinct ServiceAccounts and database Secrets for the four stages. Downstream Jobs share the dedicated Gold metadata-reader Secret. Use different IRSA roles for RWS and CDB. Use the [batch runbook](README.md) for private configuration, RDS prerequisites, acceptance criteria and rollback.

From the extracted ZIP root, run the documented `docker build` with `./image` as the only build context. Build and publish just the image for the stage you are rolling out. A parent dispatches from the installed child template, which specifies the child's own image.

In the package's `workbench_backend/deployment/gold-refresh` directory:

```powershell
$ctx='YOUR_VERIFIED_EKS_CONTEXT'
$ns='YOUR_VERIFIED_NAMESPACE'
# Set the component to the one shown in this package's START-HERE.md.
$component='Gold'
./Render.ps1 -Component $component -SettingsPath ./settings.local.json -OutputPath ./jobs.rendered.json
kubectl --context $ctx -n $ns apply --dry-run=server -f ./jobs.rendered.json
kubectl --context $ctx -n $ns apply -f ./jobs.rendered.json
```

Confirm the JSON has exactly one CronJob before applying. Defaults render it suspended. Keep RWS, CDB and PDPA suspended throughout the rollout. Only Gold has an active clock schedule.

## Enable only the intended dispatch

Use the parent package's directory and settings file. Re-render and server-dry-run the parent before every apply. `-EnableGoldSchedule` preserves the enabled schedule in the rendered Gold manifest. Omit it if Gold should stay suspended during acceptance.

```powershell
# After Gold-only acceptance, start scheduling Gold without child dispatch.
./Render.ps1 -Component Gold -EnableGoldSchedule -SettingsPath ./settings.local.json -OutputPath ./jobs.rendered.json

# After installing RWS, in the Gold package directory.
./Render.ps1 -Component Gold -DispatchRws -EnableGoldSchedule -SettingsPath ./settings.local.json -OutputPath ./jobs.rendered.json

# After installing CDB, in the Gold package directory.
./Render.ps1 -Component Gold -DispatchRws -DispatchCdb -EnableGoldSchedule -SettingsPath ./settings.local.json -OutputPath ./jobs.rendered.json

# After installing PDPA, in the Gold package directory.
./Render.ps1 -Component Gold -DispatchRws -DispatchCdb -DispatchPdpa -EnableGoldSchedule -SettingsPath ./settings.local.json -OutputPath ./jobs.rendered.json
```

Each command describes the parent's complete dispatch state. Include `-DispatchRws` again when adding CDB so the RWS trigger stays active. Apply only the command for the current stage.

For an upgrade from CDB-side PDPA dispatch, suspend Gold and let active Jobs finish. Apply the updated CDB package first to clear its previous Job grants. Then apply the Gold package with the desired switches and schedule.

For a coordinated run, look up the Gold worker with `kubectl get jobs -l "batch.workbench/coordinator-job=COORDINATOR_JOB_NAME"`, then find the child Jobs with `kubectl get jobs -l "batch.workbench/gold-job=GOLD_WORKER_JOB_NAME"`. Use the target namespace and context for both commands. Use the next scheduled Gold run for end-to-end acceptance, or coordinate one manual Gold run when the relevant owners are ready. Repeated Gold publications on the same Singapore date can conflict with an existing RWS or CDB file-delivery receipt for that date.

To pause a child, reapply its parent's configuration without that dispatch switch. Keep any other approved dispatch switches and the intended Gold schedule. Check separately for active Jobs before pausing or reversing business processing.
