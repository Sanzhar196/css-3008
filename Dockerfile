FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY src src
RUN mvn -B -ntp -DskipTests package

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
RUN groupadd --system --gid 10001 posttrack \
    && useradd --system --uid 10001 --gid posttrack posttrack
COPY --from=build /src/target/*.jar app.jar
USER 10001:10001
ENV SPRING_PROFILES_ACTIVE=prod PORT=8082
EXPOSE 8082
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
