FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -DskipTests package

FROM eclipse-temurin:21-jre-alpine AS inbox
WORKDIR /app
RUN addgroup -S inbox && adduser -S -G inbox inbox
COPY --from=build /workspace/target/inbox-service-1.0.0.jar /app/inbox.jar
USER inbox
EXPOSE 8083
ENTRYPOINT ["java", "-jar", "/app/inbox.jar"]

FROM eclipse-temurin:21-jre-alpine AS entra
WORKDIR /app
RUN addgroup -S entra && adduser -S -G entra entra
COPY --from=build /workspace/target/entra-service-1.0.0.jar /app/service.jar
COPY database/*.sql /app/migrations/
ADD --chmod=644 https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem
USER entra
EXPOSE 8095
ENTRYPOINT ["java","-jar","/app/service.jar"]
