FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S entra && adduser -S -G entra entra
COPY target/entra-service-1.0.0.jar /app/service.jar
COPY database/*.sql /app/migrations/
ADD --chmod=644 https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem
USER entra
EXPOSE 8095
ENTRYPOINT ["java","-jar","/app/service.jar"]
