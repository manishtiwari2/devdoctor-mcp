package dev.devdoctor.mcp;

import dev.devdoctor.diagnostic.RootCauseEngine;
import dev.devdoctor.log.LogAnalyzer;
import dev.devdoctor.project.ProjectAnalyzer;
import dev.devdoctor.project.ProjectDetector;
import dev.devdoctor.security.WorkspacePolicy;
import dev.devdoctor.system.SystemDiagnostics;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class StdioMcpServerTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    @Timeout(15)
    void exchangesJsonRpcMessagesOverStdio(@TempDir Path workspace) throws IOException {
        var policy = new WorkspacePolicy(workspace);
        var application = new StdioMcpServer(new ProjectDetector(policy), new ProjectAnalyzer(policy),
                new SystemDiagnostics(policy), new LogAnalyzer(), policy, new RootCauseEngine(List.of()));

        try (var input = new PipedInputStream();
             var output = new PipedOutputStream();
             var requests = new PrintWriter(new PipedOutputStream(input), true, UTF_8);
             var responses = new BufferedReader(new InputStreamReader(new PipedInputStream(output), UTF_8))) {
            var server = application.start(new StdioServerTransportProvider(McpJsonDefaults.getMapper(), input, output));
            try {
                var client = new Client(requests, responses);
                var init = client.call(1, "initialize", Map.of("protocolVersion", "2025-11-25",
                        "capabilities", Map.of(), "clientInfo", Map.of("name", "test", "version", "1")));
                assertEquals("devdoctor-mcp", init.at("/serverInfo/name").asString());
                assertTrue(init.at("/capabilities/tools").isObject());
                requests.println("""
                        {"jsonrpc":"2.0","method":"notifications/initialized","params":{}}""");

                var tools = client.call(2, "tools/list", Map.of()).path("tools");
                assertTrue(tools.valueStream().anyMatch(tool -> "analyze_logs".equals(tool.path("name").asString())
                        && "object".equals(tool.at("/outputSchema/type").asString())));

                var result = client.call(3, "tools/call", Map.of("name", "analyze_logs",
                        "arguments", Map.of("log", "java.lang.ClassNotFoundException: example.Missing")));
                assertFalse(result.path("isError").asBoolean(false));
                var structured = result.path("structuredContent");
                assertEquals("MISSING_DEPENDENCY", structured.at("/findings/0/ruleId").asString());
                assertEquals("text", result.at("/content/0/type").asString());
                assertEquals(structured, JSON.readTree(result.at("/content/0/text").asString()));

                var invalid = client.call(4, "tools/call", Map.of("name", "analyze_logs", "arguments", Map.of()));
                assertTrue(invalid.path("isError").asBoolean());
                assertEquals("INVALID_ARGUMENT", invalid.at("/structuredContent/error/code").asString());
                assertEquals("text", invalid.at("/content/0/type").asString());
                assertEquals("Diagnostic failed: " + invalid.at("/structuredContent/error/message").asString(),
                        invalid.at("/content/0/text").asString());
            } finally {
                server.closeGracefully();
            }
        }
    }

    private record Client(PrintWriter requests, BufferedReader responses) {
        JsonNode call(int id, String method, Map<String, Object> params) throws IOException {
            requests.println(JSON.writeValueAsString(Map.of(
                    "jsonrpc", "2.0", "id", id, "method", method, "params", params)));
            String line = responses.readLine();
            assertNotNull(line, method);
            var response = JSON.readTree(line);
            assertEquals("2.0", response.path("jsonrpc").asString());
            assertEquals(id, response.path("id").asInt());
            assertFalse(response.has("error"), line);
            return response.path("result");
        }
    }
}
