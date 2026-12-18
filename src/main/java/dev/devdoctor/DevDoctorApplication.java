package dev.devdoctor;

import dev.devdoctor.mcp.StdioMcpServer;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;

@SpringBootApplication
public class DevDoctorApplication {
    public static void main(String[] args) {
        ConfigurableApplicationContext context = SpringApplication.run(DevDoctorApplication.class, args);
        if (Boolean.parseBoolean(System.getenv().getOrDefault("DEVDOC_MCP_STDIO", "true"))) {
            context.getBean(StdioMcpServer.class).run();
        }
    }
}
