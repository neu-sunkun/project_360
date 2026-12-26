FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -DskipTests package
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /workspace/target/inhousesystems-service-1.0.0.jar /app/service.jar
# Amazon RDS certificate authorities: the chart's database URLs use sslmode=verify-full with this file, and the JDK does
# not trust them by default.
ADD --chmod=644 https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/service.jar"]
