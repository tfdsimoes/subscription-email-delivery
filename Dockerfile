ARG MODULE=public-service

FROM eclipse-temurin:25-jdk-noble AS build
ARG MODULE
WORKDIR /workspace
COPY . .
RUN chmod +x ./mvnw \
    && ./mvnw --batch-mode --no-transfer-progress -pl "${MODULE}" -am package -DskipTests \
    && mkdir -p /out \
    && cp "${MODULE}"/target/*.jar /out/app.jar

FROM eclipse-temurin:25-jre-noble AS runtime
RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --home-dir /app app \
    && mkdir -p /app \
    && chown app:app /app
WORKDIR /app
COPY --from=build --chown=10001:10001 /out/app.jar /app/app.jar
USER 10001:10001
EXPOSE 8080
HEALTHCHECK --interval=10s --timeout=3s --start-period=45s --retries=12 \
    CMD curl --fail --silent --show-error --max-time 2 http://127.0.0.1:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
