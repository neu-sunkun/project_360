# Optional daily processing scheduler

Deploy the [owning service workers](../shared_services/daily_processing/README.md) for manual runs and UAT acceptance.
This Helm release submits authenticated schedule requests through the Gateway to the owning services. The service
ledger records processing status and diagnostics.

Generate the two UAT handoff ZIPs with `deployment/Build-UatPackages.ps1 -OutputDirectory <directory>`.
The destination directory must already exist. Each ZIP includes a `START-HERE.md` for its rollout.

Build the scheduler image from this folder using the descriptor in `deployment/dev-deploy.json`. The chart
defaults to an omitted scheduler. To install it, set these values in the environment overlay.

```yaml
scheduler:
  enabled: true
  gatewayOrigin: https://YOUR_INTERNAL_GATEWAY
  workloadAudience: workbench-service-exchange
schedules:
  gold: {schedule: "0 10 * * 1-5", suspend: true}
```

Set the Gateway's `dailyProcessing.schedulerNamespace` to the scheduler namespace and enable its workload token
review. For a private CA, set `scheduler.gatewayCaConfigMap` to a ConfigMap containing `ca.crt`. Each job uses
its own `workbench-schedule-<job>` ServiceAccount. The schedule container needs network access to the Gateway.

After manual UAT succeeds, set `schedules.gold.suspend: false` to enable the Singapore schedule. Gold starts its
dependent jobs just as a manual run does. RWS, CDB and PDPA have no independent schedule by default. For a
separate cadence, supply its cron expression and enable that schedule. Follow results in Daily Processing.
