# =========================================================================
# InvoiceMate - Multi-Stage Production Dockerfile
# Builds Java 21 Spring Boot JAR and bundles frontend/ beside it.
# Works cleanly on Render, Railway, Koyeb, Fly.io, or any VPS.
# =========================================================================

# Stage 1: Build Spring Boot JAR
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /build/backend

COPY backend/pom.xml ./pom.xml
RUN mvn dependency:go-offline -B

COPY backend/src ./src
RUN mvn clean package -DskipTests -B

# Stage 2: Lightweight JRE Runtime (Jammy includes standard fonts for PDF generation)
FROM eclipse-temurin:21-jre-jammy
WORKDIR /app/backend

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl ca-certificates fonts-dejavu-core \
    && rm -rf /var/lib/apt/lists/*

COPY --from=build /build/backend/target/*.jar /app/backend/app.jar
COPY frontend /app/frontend

RUN mkdir -p /app/backend/uploads/logos /app/backend/uploads/signatures

ENV PORT=8080
ENV SPRING_PROFILES_ACTIVE=postgres

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=45s --retries=3 \
  CMD curl -fsS http://localhost:${PORT:-8080}/api/public/health || exit 1

ENTRYPOINT ["sh", "-c", "java -Dserver.port=${PORT:-8080} -Xms96m -Xmx260m -XX:MaxMetaspaceSize=108m -XX:ReservedCodeCacheSize=32m -XX:TieredStopAtLevel=1 -Xss256k -XX:MaxDirectMemorySize=32m -XX:+UseSerialGC -Djava.security.egd=file:/dev/./urandom -jar /app/backend/app.jar"]
