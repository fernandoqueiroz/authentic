FROM eclipse-temurin:21-jre

WORKDIR /app
COPY target/authentic-0.0.1-SNAPSHOT.jar /app/authentic.jar

EXPOSE 8085

ENTRYPOINT ["sh", "-c", "exec java ${JAVA_OPTS:-} -jar /app/authentic.jar"]
