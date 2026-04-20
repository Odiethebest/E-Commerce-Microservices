FROM maven:3.9.6-eclipse-temurin-17 AS build
WORKDIR /workspace

# Build and install A2 generated client first
COPY clients/generated-client ./clients/generated-client
RUN mvn -f clients/generated-client/pom.xml -DskipTests install

# Then build shopping-cart service with SDK dependency
COPY services/shopping-cart-service ./services/shopping-cart-service
RUN mvn -f services/shopping-cart-service/pom.xml clean package -DskipTests

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

COPY --from=build /workspace/services/shopping-cart-service/target/shopping-cart-service-0.0.1-SNAPSHOT.jar app.jar

EXPOSE 8081

ENTRYPOINT ["java", "-jar", "app.jar"]
