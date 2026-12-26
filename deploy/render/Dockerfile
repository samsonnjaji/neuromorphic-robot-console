# Runs a published NRC release on a small free server, so the host does not have to build the apps.
FROM eclipse-temurin:17-jre-alpine
ARG NRC_VERSION=1.3.0
ADD https://github.com/samsonnjaji/neuromorphic-robot-console/releases/download/v${NRC_VERSION}/platform-api-${NRC_VERSION}.zip /tmp/nrc.zip
RUN unzip -q /tmp/nrc.zip -d /opt && mv /opt/platform-api-${NRC_VERSION} /opt/nrc && rm /tmp/nrc.zip && adduser -S -u 10001 nrc
USER 10001
# Render sends traffic to PORT, 10000 by default. The Java options cut the start on a 0.1 CPU server from 126 to 73 seconds.
ENV NRC_API_HOST=0.0.0.0 NRC_API_PORT=10000 NRC_WEB_DIR=/opt/nrc/web \
    JAVA_OPTS="-XX:TieredStopAtLevel=1 -XX:+UseSerialGC -Xss512k"
EXPOSE 10000
ENTRYPOINT ["/opt/nrc/bin/platform-api"]
