FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY src ./src
RUN mvn -B -q -DskipTests package dependency:copy-dependencies

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /build/target/classes ./classes
COPY --from=build /build/target/dependency ./dependency
ENV BIND_HOST=0.0.0.0 LAB_DIAGNOSTICS=false LOG_LEVEL=INFO
USER 10001:10001
EXPOSE 8081
ENTRYPOINT ["java", "--add-modules", "jdk.httpserver", "-cp", "/app/classes:/app/dependency/*", "devsenior.pedidos.Main"]
