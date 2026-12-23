# Build from the repository root after: ./gradlew :platform-api:installDist
FROM eclipse-temurin:17-jre-alpine
RUN adduser -S -u 10001 nrc
COPY services/platform-api/build/install/platform-api /opt/nrc
USER 10001
ENV NRC_API_HOST=0.0.0.0 NRC_API_PORT=8080 NRC_WEB_DIR=/opt/nrc/web
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=5s --start-period=30s CMD wget -qO- http://127.0.0.1:$NRC_API_PORT/api/v1/ready || exit 1
ENTRYPOINT ["/opt/nrc/bin/platform-api"]
