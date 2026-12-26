# Master Search EKS prerequisites

1. Preserve favourites and history in the mastersearch schema. Follow [database provisioning](../../database/README.md) for the target environment.
2. Fill the mastersearch copy set and check the publication in gold_copy.state. Schedule updates through the [database jobs](../database_jobs/README.md).
3. Set database.host to the Aurora endpoint and serviceAccount.roleArn to the role trusted by mastersearch-service (IRSA), or serviceAccount.name with podIdentity: true (EKS Pod Identity, UAT). Allow rds-db:connect to the environment's mastersearch_role. The image includes the RDS CA bundle.
4. Set CLIENT360_SERVICE_URL and provision the mastersearch-service-feature-signing Secret and workbench-feature-trust ConfigMap.
5. Check deployment rollout and /ready, then test search, favourites, history, EAM and export.

Run deployment/test-chart.sh with Helm and Node. The secret preflight also requires jq.
