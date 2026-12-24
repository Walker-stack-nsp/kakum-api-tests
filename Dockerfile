# Runs the API test suite against a Kakum API that is already running.
FROM maven:3.9.9-eclipse-temurin-21

# The suite only sends HTTP requests, so it does not need root.
RUN useradd --create-home tester
USER tester
WORKDIR /home/tester/suite
# The image's start script copies Maven settings here, so it must be a folder tester owns.
ENV MAVEN_CONFIG=/home/tester/.m2

# Dependencies first, so Docker reuses this layer until pom.xml changes.
COPY --chown=tester pom.xml .
RUN mvn -B -q dependency:go-offline

COPY --chown=tester src ./src

# Where the API is. Override with: docker run -e API_BASE_URL=...
ENV API_BASE_URL=http://localhost:8080
CMD ["sh", "-c", "mvn -B test -Dapi.base-url=\"$API_BASE_URL\""]
