# UAT optional daily processing scheduler

Accept manual runs from `01-uat-service-processing.zip` first. This archive schedules authenticated requests to the Gateway. The owning services execute all database work and record the results.

## Gateway and identity

- Set `dailyProcessing.enabled: true`, `dailyProcessing.mode: service`, and `dailyProcessing.schedulerNamespace` to the scheduler release namespace on the Gateway. The existing manual-run flag is independent.
- Enable Gateway workload authentication with `serviceAuth.enabled: true`. Give its ServiceAccount the approved Kubernetes TokenReview permission. Use the existing Gateway signing Secret configured under `serviceAuth.signingSecret`. Match `serviceAuth.workloadAudience` to the scheduler's `scheduler.workloadAudience`, which defaults to `workbench-service-exchange`.
- The chart creates a ServiceAccount named `workbench-schedule-<job>` per configured schedule and mounts a projected workload token for that identity. Allow egress to the approved HTTPS Gateway origin and image pulls. For a private Gateway CA, configure `scheduler.gatewayCaConfigMap` with ConfigMap key `ca.crt`. The scheduler needs no RDS, Redshift, or S3 access.

## Build and render

From the extracted root, use the scheduler component as the build context.

```bash
cd services/database_jobs
docker build -f deployment/docker/database-jobs.Dockerfile -t REGISTRY/database-jobs:VERSION .
bash deployment/test-chart.sh
```

Release the image to the approved registry. Render against UAT with `deployment/uat.yaml` and a vendor values file, setting the registry and image tag. An example vendor values file follows.

```yaml
scheduler:
  enabled: true
  gatewayOrigin: https://YOUR_INTERNAL_GATEWAY
  workloadAudience: workbench-service-exchange
schedules:
  gold: {schedule: "0 10 * * 1-5", suspend: true}
```

```bash
helm template database-jobs deployment/chart -n "$UAT_NAMESPACE" -f deployment/uat.yaml -f "$UAT_VALUES" --set registry="$REGISTRY" --set image.tag="$VERSION"
```

In the approved UAT context, apply the same values with `helm upgrade --install`. Review the old release and preserve any required Job history before replacing older CronJob templates. Keep Gold suspended for the first check, then activate it by setting `schedules.gold.suspend: false`. Gold's default cadence is weekdays at 10:00 a.m. Singapore time. RWS, CDB and PDPA run through the database processing chain. Configure independent schedules for them only when a separate cadence is required.

A scheduler Job succeeds when the Gateway accepts its request. Use **Administration → Daily Processing** to verify the processing result. See the [chart reference](services/database_jobs/README.md) for the scheduler defaults.
