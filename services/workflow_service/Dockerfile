FROM maven:3.9.11-eclipse-temurin-21-alpine AS build
WORKDIR /workspace
COPY pom.xml ./pom.xml
RUN mvn -DskipTests dependency:go-offline
COPY src ./src
RUN mvn -DskipTests package

FROM eclipse-temurin:21.0.13.1_2-jre-alpine
RUN addgroup -S workflow && adduser -S workflow -G workflow
WORKDIR /app
COPY --from=build /workspace/target/workflow-service-*.jar app.jar
# Amazon RDS certificate authorities: the chart's database URLs use sslmode=verify-full with this file, and the JDK does
# not trust them by default.
ADD --chmod=644 https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem
USER workflow
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
