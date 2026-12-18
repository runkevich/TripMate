FROM eclipse-temurin:27-jdk AS build
WORKDIR /workspace
COPY . .
RUN GRADLE_USER_HOME=/tmp/gradle ./gradlew installDist --no-daemon

FROM eclipse-temurin:27-jre
WORKDIR /app
COPY --from=build /workspace/build/install/TripMate ./
ENV HOST=0.0.0.0
ENV PORT=8080
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 CMD wget -qO- http://127.0.0.1:8080/api/tripmate/health || exit 1
CMD ["./bin/TripMate"]
