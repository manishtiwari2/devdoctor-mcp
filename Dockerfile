FROM eclipse-temurin:21-jre
WORKDIR /app
COPY target/devdoctor-mcp-0.1.0-SNAPSHOT.jar /app/devdoctor.jar
ENV DEVDOC_WORKSPACE=/workspace DEVDOC_MCP_STDIO=true
VOLUME ["/workspace"]
ENTRYPOINT ["java","-jar","/app/devdoctor.jar"]
