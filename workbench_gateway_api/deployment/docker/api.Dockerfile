# Deployment build of the API for EKS dev: the repo's Dockerfile, plus the deployed module registry and the Amazon RDS
# certificate authorities. The repo's Dockerfile stays as it is for local Compose.
#
# Build context: the repo root; api.Dockerfile.dockerignore keeps .env files, .local archives and tests out.
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY src/main ./src/main
RUN mvn -B -q -DskipTests package

# The registry this deployment serves (deployed-registry.mjs). MFE_KEYS comes from dev-deploy.json.
FROM node:26.13.0-alpine AS registry
ARG MFE_KEYS
COPY src/main/resources/config/modules.json deployment/docker/deployed-registry.mjs /registry/
RUN MFE_KEYS="$MFE_KEYS" node /registry/deployed-registry.mjs /registry/modules.json /registry/deployed.json

# Runs as any non-root UID (the chart's ROSA-like one), so nothing here is owned by a built-in user.
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /workspace/target/workbench-backend-1.0.0.jar /app/backend.jar
COPY --from=registry /registry/deployed.json /app/config/modules.json
# Amazon RDS certificate authorities: the chart's database URLs use sslmode=verify-full with this as sslrootcert.
# RDS enforces TLS (rds.force_ssl); the JDK's trust store does not include these.
ADD --chmod=644 https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem
EXPOSE 4000
ENTRYPOINT ["java", "-jar", "/app/backend.jar"]
