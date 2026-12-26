# Database jobs

- This optional chart deploys schedulers. Each pod submits one authenticated request to its owning service through the Gateway.
- Keep one bound ServiceAccount per job. Keep database, Redshift and S3 credentials in the owner deployments.
- Enable Gold's schedule after the manual run is accepted. Downstream processing is reactive by default.
- Owner SQL stays DBA-run. Run `deployment/test-chart.sh` after chart changes.
