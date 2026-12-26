ARG NODE_IMAGE=node:22-bookworm-slim@sha256:4b150b48b4116e2a22f2c39cc27025fbf4f153e2078fd3b14d159fdb5c7279da
FROM ${NODE_IMAGE}
WORKDIR /opt/workbench
COPY workbench_gateway_api/tools/data-import/package.json workbench_gateway_api/tools/data-import/package-lock.json ./workbench_gateway_api/tools/data-import/
RUN npm --prefix workbench_gateway_api/tools/data-import ci --omit=dev --ignore-scripts && npm cache clean --force
COPY workbench_gateway_api/tools/data-import/database-auth.js workbench_gateway_api/tools/data-import/gold-indexes.js workbench_gateway_api/tools/data-import/gold-job-checkpoint.js workbench_gateway_api/tools/data-import/migrate-client-data.js workbench_gateway_api/tools/data-import/role-names.js ./workbench_gateway_api/tools/data-import/
COPY workbench_gateway_api/deployment/gold-refresh/batch-runtime.cjs workbench_gateway_api/deployment/gold-refresh/downstream-batch.cjs workbench_gateway_api/deployment/gold-refresh/gold-copies.cjs workbench_gateway_api/deployment/gold-refresh/*-runner.cjs workbench_gateway_api/deployment/gold-refresh/cdb-outbound.cjs workbench_gateway_api/deployment/gold-refresh/rws-files.cjs workbench_gateway_api/deployment/gold-refresh/s3-outbound.cjs ./workbench_gateway_api/deployment/gold-refresh/
COPY workbench_gateway_api/deployment/gold-refresh/rws-outbound/definition.json ./workbench_gateway_api/deployment/gold-refresh/rws-outbound/
COPY services/shared_services/batch-export/run.mjs ./workbench_gateway_api/deployment/gold-refresh/batch-export/run.mjs
COPY services/cdb_service/processing/outbound/ ./workbench_gateway_api/deployment/gold-refresh/cdb-outbound/
COPY services/client360_service/processing/ ./services/client360_service/processing/
COPY services/mastersearch_service/processing/ ./services/mastersearch_service/processing/
COPY services/cdb_service/processing/ ./services/cdb_service/processing/
COPY services/inhousesystems_service/processing/ ./services/inhousesystems_service/processing/
COPY services/shared_services/daily_processing/queue.cjs services/shared_services/daily_processing/worker.cjs ./services/shared_services/daily_processing/
USER node
ENTRYPOINT ["node", "/opt/workbench/services/shared_services/daily_processing/worker.cjs"]
