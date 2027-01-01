# syntax=docker/dockerfile:1

FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY core/pom.xml core/
COPY storage/pom.xml storage/
COPY models/pom.xml models/
COPY api/pom.xml api/
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q dependency:go-offline -pl api -am || true
COPY . .
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q -DskipTests package -pl api -am

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 personalai
USER personalai
WORKDIR /app
COPY --from=build /src/api/target/personalai.jar app.jar
ENV PERSONALAI_BIND_ADDRESS=0.0.0.0
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
