# Runtime only: the jar that `mvn -B -ntp verify` produced and tested is the jar that ships
# (docs/platform/container-image.md). Build it before building this image.
FROM registry.access.redhat.com/ubi9/openjdk-21-runtime:1.24
WORKDIR /app
COPY target/notification-service-*.jar app.jar

ADD --chmod=644 https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem
EXPOSE 8082
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
