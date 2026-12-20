FROM eclipse-temurin:21-jre
WORKDIR /app
ARG JAR_FILE=target/devdoctor-mcp-0.1.0.jar
COPY ${JAR_FILE} /app/devdoctor.jar
ENV DEVDOC_WORKSPACE=/workspace DEVDOC_MCP_STDIO=true
VOLUME ["/workspace"]
ENTRYPOINT ["java","-jar","/app/devdoctor.jar"]
