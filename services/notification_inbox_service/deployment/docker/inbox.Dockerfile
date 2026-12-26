# Independent cloud build. Local Compose's prebuilt-jar workflow is unchanged.
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY src/main ./src/main
RUN mvn -B -q -DskipTests package
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /workspace/target/inbox-service-1.0.0.jar /app/inbox.jar
ADD --chmod=644 https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem
USER 1000680000:0
EXPOSE 8083
ENTRYPOINT ["java","-jar","/app/inbox.jar"]
