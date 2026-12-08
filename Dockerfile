# One container: the server, with the built web app inside it.
FROM node:22-alpine AS web
WORKDIR /web
COPY web/package.json web/package-lock.json ./
RUN npm ci
COPY web/ ./
RUN npm run build

FROM maven:3.9-eclipse-temurin-21 AS server
WORKDIR /server
COPY server/pom.xml ./
RUN mvn -q -B dependency:go-offline
COPY server/src ./src
COPY --from=web /web/dist ./src/main/resources/static
RUN mvn -q -B -DskipTests package

FROM eclipse-temurin:21-jre
RUN useradd --system --create-home app && mkdir /data && chown app /data
USER app
COPY --from=server /server/target/server-*.jar /app.jar
# A public copy is a demo: canned screens, no Claude calls, data emptied daily.
ENV SERVER_ADDRESS=0.0.0.0 SDUI_DEMO=true SDUI_DB=/data/sdui JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=70
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app.jar"]
