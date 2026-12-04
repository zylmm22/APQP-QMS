FROM node:24-alpine AS frontend-build
WORKDIR /workspace/frontend
COPY frontend/package*.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM maven:3.9-eclipse-temurin-21 AS backend-build
WORKDIR /workspace
COPY backend/ ./backend/
COPY --from=frontend-build /workspace/frontend/dist ./frontend/dist
# 默认执行后端测试；仅在资源受限或已单独跑过测试时显式跳过：
#   docker build --build-arg SKIP_TESTS=true ...
ARG SKIP_TESTS=false
RUN if [ "$SKIP_TESTS" = "true" ]; then \
        mvn -B -f backend/pom.xml -DskipTests package; \
    else \
        mvn -B -f backend/pom.xml package; \
    fi

FROM eclipse-temurin:21-jre-jammy AS runtime
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=backend-build /workspace/backend/boot/target/apqp-qms.jar ./apqp-qms.jar
EXPOSE 8080
HEALTHCHECK --start-period=90s --interval=10s --timeout=5s --retries=6 \
  CMD curl -fsS http://127.0.0.1:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/apqp-qms.jar"]
