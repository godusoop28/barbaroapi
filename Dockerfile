# syntax=docker/dockerfile:1
# ---------- Etapa 1: compilación (Maven + Java 21) ----------
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY src/ src/
# Las pruebas se ejecutan en CI (requieren PostgreSQL); aquí sólo se empaqueta.
RUN ./mvnw -B -q package -DskipTests && cp target/barbaroapi.jar /app/app.jar

# ---------- Etapa 2: ejecución (JRE 21, usuario sin privilegios) ----------
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN groupadd --system app && useradd --system --gid app --home /app app
COPY --from=build --chown=app:app /app/app.jar /app/app.jar
# Catálogo real (JSON + fotografías) para la carga controlada; sólo se usa si se activa BARBARO_CATALOG_SEED_ENABLED.
COPY --chown=app:app data/catalog/ /app/catalog/
USER app
ENV SPRING_PROFILES_ACTIVE=prod \
    PORT=8080 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -Duser.timezone=UTC -Dfile.encoding=UTF-8"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
