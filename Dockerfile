FROM eclipse-temurin:21-jre

WORKDIR /app
COPY target/authentic-*.jar /app/authentic.jar

EXPOSE 8085

ENTRYPOINT ["sh", "-c", "exec java ${JAVA_OPTS:-} -jar /app/authentic.jar"]
