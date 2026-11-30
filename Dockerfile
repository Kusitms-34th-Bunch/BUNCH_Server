FROM eclipse-temurin:21-jre-jammy

RUN useradd --system --create-home --user-group app
WORKDIR /app
COPY --chown=app:app build/libs/app.jar app.jar
USER app
HEALTHCHECK --interval=15s --timeout=5s --start-period=60s --retries=3 \
    CMD ["curl", "--fail", "--silent", "--show-error", "--max-time", "3", "http://127.0.0.1:8081/actuator/health"]
ENTRYPOINT ["java", "-jar", "app.jar"]
