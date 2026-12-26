# EKS build retains the gateway's verified Amazon RDS certificate bundle.
# Context: services/export_service/ only. Local Compose continues using its existing Dockerfile.
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY src/main ./src/main
RUN mvn -B -q -DskipTests package
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /workspace/target/export-1.0.0.jar /app/service.jar
ADD --chmod=644 https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/service.jar"]
