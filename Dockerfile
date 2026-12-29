FROM maven:3-eclipse-temurin-25 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src src
RUN mvn -q -B package -DskipTests

FROM eclipse-temurin:25-jre
COPY --from=build /src/target/uptime-poller.jar /app/uptime-poller.jar
ENV SPRING_CONFIG_IMPORT=file:/config/poller.yml
USER 1000
ENTRYPOINT ["java", "-jar", "/app/uptime-poller.jar"]
