FROM eclipse-temurin:25-jre-alpine
RUN addgroup -S stockpilot && adduser -S stockpilot -G stockpilot
ARG JAR_FILE=stockpilot-app/build/libs/stockpilot-app-0.1.0-SNAPSHOT.jar
COPY ${JAR_FILE} /stockpilot/stockpilot.jar
USER stockpilot
# Heap follows the container's memory limit (the Helm chart sets it)
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
EXPOSE 8080
ENTRYPOINT ["java","-jar","/stockpilot/stockpilot.jar"]
