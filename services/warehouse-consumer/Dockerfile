# ── Stage 1: Build ────────────────────────────────────────────────────────────
FROM maven:3.9-eclipse-temurin-17 AS builder

WORKDIR /build

# Copy pom first — lets Docker cache the dependency download layer separately
COPY pom.xml .
RUN mvn dependency:go-offline -q

# Copy source and build fat jar
COPY src ./src
RUN mvn package -DskipTests -q

# ── Stage 2: Runtime ──────────────────────────────────────────────────────────
FROM eclipse-temurin:17-jre-alpine

WORKDIR /app

# Copy only the fat jar from the build stage
COPY --from=builder /build/target/warehouse-consumer-1.0-SNAPSHOT.jar app.jar

# ── Environment variable defaults (override via docker-compose or ECS task def) ─
ENV RABBITMQ_HOST=rabbitmq
ENV RABBITMQ_PORT=5672
ENV RABBITMQ_USER=guest
ENV RABBITMQ_PASS=guest
ENV RABBITMQ_VHOST=/
ENV QUEUE_NAME=warehouse_queue
ENV NUM_CONSUMER_THREADS=10

# This is a standalone consumer — no HTTP port to expose

ENTRYPOINT ["java", "-jar", "app.jar"]
