FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -DskipTests package
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S workbench && adduser -S -G workbench workbench
ADD --chmod=644 https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem
COPY --from=build /workspace/target/cdb-service-1.0.0.jar /app/service.jar
USER workbench
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/service.jar"]
