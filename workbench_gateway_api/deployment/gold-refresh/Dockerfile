ARG NODE_IMAGE=node:22-bookworm-slim@sha256:4b150b48b4116e2a22f2c39cc27025fbf4f153e2078fd3b14d159fdb5c7279da
ARG KUBECTL_IMAGE=registry.k8s.io/kubectl:v1.36.4@sha256:b8d523e7b8cdc5e3caa0f8891ee9f504abf137dec786e6e0ddd33e4f272c2f13
FROM ${KUBECTL_IMAGE} AS cli
FROM ${NODE_IMAGE}
WORKDIR /opt/workbench/tools/data-import
COPY tools/data-import/package.json tools/data-import/package-lock.json ./
RUN npm ci --omit=dev --ignore-scripts && npm cache clean --force
COPY tools/data-import/migrate-client-data.js tools/data-import/gold-job-checkpoint.js tools/data-import/role-names.js tools/data-import/database-auth.js tools/data-import/gold-indexes.js ./
COPY --from=owners /client360_service/processing/gold-import.cjs ./gold-import.cjs
COPY deployment/gold-refresh/run.cjs deployment/gold-refresh/recover.cjs deployment/gold-refresh/kubernetes.cjs /opt/workbench/deployment/gold-refresh/
COPY deployment/gold-refresh/gold-coordinator.cjs /opt/workbench/deployment/gold-refresh/
COPY deployment/gold-refresh/batch-runtime.cjs deployment/gold-refresh/downstream-batch.cjs deployment/gold-refresh/*-runner.cjs /opt/workbench/deployment/gold-refresh/
COPY deployment/gold-refresh/gold-copies.cjs /opt/workbench/deployment/gold-refresh/
COPY --from=owners /client360_service/processing/gold-runner.cjs /opt/workbench/deployment/gold-refresh/owner-gold-runner.cjs
COPY --from=owners /client360_service/processing/client360-runner.cjs /opt/workbench/deployment/gold-refresh/owner-client360-runner.cjs
COPY --from=owners /mastersearch_service/processing/mastersearch-runner.cjs /opt/workbench/deployment/gold-refresh/owner-mastersearch-runner.cjs
COPY --from=owners /cdb_service/processing/cdb-runner.cjs /opt/workbench/deployment/gold-refresh/owner-cdb-runner.cjs
COPY --from=owners /inhousesystems_service/processing/rws-runner.cjs /opt/workbench/deployment/gold-refresh/owner-rws-runner.cjs
COPY --from=owners /inhousesystems_service/processing/pdpa-runner.cjs /opt/workbench/deployment/gold-refresh/owner-pdpa-runner.cjs
COPY deployment/gold-refresh/rws-files.cjs /opt/workbench/deployment/gold-refresh/
COPY deployment/gold-refresh/s3-outbound.cjs deployment/gold-refresh/cdb-outbound.cjs /opt/workbench/deployment/gold-refresh/
COPY deployment/gold-refresh/rws-outbound/definition.json /opt/workbench/deployment/gold-refresh/rws-outbound/
COPY --from=batchexport /run.mjs /opt/workbench/deployment/gold-refresh/batch-export/run.mjs
COPY --from=cdboutbound /definition.json /export.sql /opt/workbench/deployment/gold-refresh/cdb-outbound/
USER node
COPY --from=cli /bin/kubectl /usr/local/bin/kubectl
ENTRYPOINT ["node", "/opt/workbench/deployment/gold-refresh/run.cjs"]
