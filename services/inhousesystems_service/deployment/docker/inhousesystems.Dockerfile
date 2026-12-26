# Deploy-only image: the root Dockerfile plus the RDS CA bundle that the chart's database URLs verify against.
# The root Dockerfile stays as it is for local docker compose.
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -DskipTests package
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /workspace/target/inhousesystems-service-1.0.0.jar /app/service.jar
ADD --chmod=644 https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/service.jar"]
