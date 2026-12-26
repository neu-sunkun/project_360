# Runtime only: the jar that `mvn -B -ntp verify` produced and tested is the jar that ships. Build it first.
FROM registry.access.redhat.com/ubi9/openjdk-21-runtime:1.24
WORKDIR /app
COPY target/pif-service-*.jar app.jar
# Amazon RDS certificate authorities: the chart's database URLs use sslmode=verify-full with this file, and the JDK does
# not trust them by default.
ADD --chmod=644 https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem

EXPOSE 8083
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
