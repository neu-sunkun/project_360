FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./
COPY src ./src
RUN mvn -B -ntp package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S mailbox && adduser -S -G mailbox mailbox
COPY --from=build /workspace/target/mailbox-intake-1.0.0.jar /app/service.jar
USER mailbox
EXPOSE 8096
ENTRYPOINT ["java", "-jar", "/app/service.jar"]
