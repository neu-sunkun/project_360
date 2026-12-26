# Build and verify the self-contained service before packaging this exact jar.
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S inbox && adduser -S -G inbox inbox
COPY target/inbox-service-1.0.0.jar /app/inbox.jar
# Amazon RDS certificate authorities: the chart's database URLs use sslmode=verify-full with this file, and the JDK does
# not trust them by default.
ADD --chmod=644 https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem
USER inbox
EXPOSE 8083
ENTRYPOINT ["java", "-jar", "/app/inbox.jar"]
