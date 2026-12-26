# Deployment image for the EKS dev cluster, built by dev-deploy-script (deployment/dev-deploy.json). The local
# Dockerfile beside pom.xml compiles inside Docker and runs as a fixed Alpine user; this one only copies the jar that
# `mvn -B -ntp verify` produced and tested, on the Red Hat UBI runtime ROSA uses, so it runs as any non-root UID.
FROM registry.access.redhat.com/ubi9/openjdk-21-runtime:1.24
WORKDIR /app
COPY target/workflow-service-*.jar app.jar

ADD --chmod=644 https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-global-bundle.pem
EXPOSE 8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
