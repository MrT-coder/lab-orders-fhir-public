# Build the service jar, then run it on a JRE. The same image runs the issuer (default profile)
# and the lab receiver (SPRING_PROFILES_ACTIVE=receiver).
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B -DskipTests package spring-boot:repackage \
    && cp target/lab-orders-fhir-*.jar /src/app.jar

FROM eclipse-temurin:17-jre
RUN useradd --system --uid 10001 --home-dir /app laborders \
    && mkdir -p /app/var/shl && chown -R laborders /app
WORKDIR /app
COPY --from=build /src/app.jar /app/app.jar
USER laborders
EXPOSE 8080 8081
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
