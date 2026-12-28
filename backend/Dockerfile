FROM eclipse-temurin:25-jdk AS build
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY src/main src/main
RUN chmod +x mvnw && ./mvnw -B -Dmaven.test.skip=true package

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /build/target/spendid-backend-*.jar /app/backend.jar
USER 10001:10001
ENTRYPOINT ["java","-XX:MaxRAMPercentage=55","-XX:+UseSerialGC","-jar","backend.jar","--spring.profiles.active=google,cloud"]
