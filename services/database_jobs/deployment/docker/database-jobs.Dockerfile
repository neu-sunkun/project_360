ARG NODE_IMAGE=node:22-bookworm-slim@sha256:4b150b48b4116e2a22f2c39cc27025fbf4f153e2078fd3b14d159fdb5c7279da
FROM ${NODE_IMAGE}
WORKDIR /opt/workbench
COPY deployment/docker/schedule.cjs ./
USER node
ENTRYPOINT ["node", "/opt/workbench/schedule.cjs"]
