# Build stage
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN mvn -B -DskipTests clean package

# Runtime stage
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /app/target/device-simulator-1.0.0.jar app.jar

EXPOSE 8090
ENTRYPOINT ["sh", "-c", "export SIMULATOR_PORT=${PORT:-8090}; exec java -Xmx192m -Xms64m -jar app.jar"]
