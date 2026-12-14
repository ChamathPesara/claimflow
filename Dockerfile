# One image: the React build is served by Spring Boot, so there is a single address.
FROM node:20-alpine AS web
WORKDIR /web
COPY frontend/package.json ./
RUN npm install
COPY frontend/ ./
RUN npm run build

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY backend/pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY backend/src ./src
COPY --from=web /web/dist ./src/main/resources/static
RUN mvn -B -q -DskipTests package

FROM eclipse-temurin:21-jre
COPY --from=build /app/target/claimflow-0.1.0.jar /app.jar
EXPOSE 10000
CMD ["java", "-jar", "/app.jar"]
