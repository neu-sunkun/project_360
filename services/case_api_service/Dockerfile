FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./pom.xml
RUN mvn -q -DskipTests dependency:go-offline
COPY src ./src
RUN mvn -q -DskipTests package

FROM eclipse-temurin:21.0.13.1_2-jre-alpine
RUN addgroup -S app && adduser -S app -G app
WORKDIR /app
COPY --from=build /workspace/target/case-api-*.jar app.jar
# Amazon RDS certificate authorities: the chart's database URLs use sslmode=verify-full with this file, and the JDK does
# not trust them by default.
ADD --chmod=644 https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem
USER app
EXPOSE 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
