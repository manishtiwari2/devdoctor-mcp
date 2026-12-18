package dev.devdoctor;

import dev.devdoctor.mcp.StdioMcpServer;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import java.util.Map;

@SpringBootApplication
public class DevDoctorApplication {
    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(DevDoctorApplication.class);
        application.setDefaultProperties(Map.of("spring.config.location", "classpath:/application.properties"));
        ConfigurableApplicationContext context = application.run(args);
        if (Boolean.parseBoolean(System.getenv().getOrDefault("DEVDOC_MCP_STDIO", "true"))) {
            context.getBean(StdioMcpServer.class).run();
        }
    }
}
