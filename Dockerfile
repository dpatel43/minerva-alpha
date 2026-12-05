FROM eclipse-temurin:25-jre-alpine
RUN addgroup -S minerva-alpha && adduser -S minerva-alpha -G minerva-alpha
ARG JAR_FILE=app/build/libs/app-0.1.0-SNAPSHOT.jar
COPY ${JAR_FILE} /minerva-alpha/app.jar
USER minerva-alpha
# Heap follows the container's memory limit (the Helm chart sets it)
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
EXPOSE 8080
ENTRYPOINT ["java","-jar","/minerva-alpha/app.jar"]
