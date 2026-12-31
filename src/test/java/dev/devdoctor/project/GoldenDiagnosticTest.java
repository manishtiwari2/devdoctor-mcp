package dev.devdoctor.project;

import dev.devdoctor.log.LogAnalyzer;
import dev.devdoctor.security.WorkspacePolicy;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GoldenDiagnosticTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Path FIXTURES = Path.of("examples/broken").toAbsolutePath();

    @ParameterizedTest
    @ValueSource(strings = {"java-mismatch", "malformed-config", "invalid-config",
            "missing-dependency", "database-failure", "dependency-conflict"})
    void comparesCompleteDiagnostic(String fixture) throws Exception {
        Path root = FIXTURES.resolve(fixture);
        var analyzer = new ProjectAnalyzer(new WorkspacePolicy(root));
        var result = switch (fixture) {
            case "dependency-conflict" -> analyzer.dependencies("");
            case "missing-dependency", "database-failure" ->
                    Map.of("findings", new LogAnalyzer().analyze(Files.readString(root.resolve("error.log"))));
            default -> Map.of("findings", analyzer.configuration(""));
        };
        compare(fixture, result, 0);
    }

    @Test
    void occupiedPort(@TempDir Path root) throws Exception {
        try (var listener = new ServerSocket()) {
            listener.bind(new InetSocketAddress("127.0.0.1", 0));
            int port = listener.getLocalPort();
            Path resources = Files.createDirectories(root.resolve("src/main/resources"));
            Files.writeString(resources.resolve("application.properties"), "server.port=" + port);
            var analyzer = new ProjectAnalyzer(new WorkspacePolicy(root));
            compare("port-conflict", Map.of("findings", analyzer.configuration("")), port);
        }
    }

    private static void compare(String fixture, Object result, int port) throws Exception {
        String snapshots = Files.readString(Path.of("src/test/resources/golden-diagnostics.json"))
                .replace("\"<jdk>\"", Integer.toString(Runtime.version().feature()))
                .replace("\"<port>\"", Integer.toString(port));
        var expected = JSON.readTree(snapshots).get(fixture);
        var actual = JSON.valueToTree(result);
        for (var finding : actual.path("findings")) {
            var report = (ObjectNode) finding;
            report.remove("timestamp");
            report.remove("durationMs");
        }
        assertEquals(expected, actual, fixture);
    }
}
