package dev.devdoctor.project;

import dev.devdoctor.log.LogAnalyzer;
import dev.devdoctor.security.WorkspacePolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class BrokenFixtureTest {
    @TempDir Path temp;
    private final Path fixtures = Path.of("examples/broken").toAbsolutePath();
    private ProjectAnalyzer analyzer(String name) { return new ProjectAnalyzer(new WorkspacePolicy(fixtures.resolve(name))); }
    private boolean has(String fixture, String rule) throws Exception {
        return analyzer(fixture).configuration("").stream().anyMatch(f -> f.ruleId().equals(rule));
    }

    @Test void detectsJavaTargetMismatchFixture() throws Exception { assertTrue(has("java-mismatch", "JAVA_VERSION_MISMATCH")); }
    @Test void detectsDuplicateExplicitMavenVersionFixture() throws Exception {
        assertTrue(analyzer("dependency-conflict").dependencies("").get("duplicateArtifactVersions").toString().contains("org.example:demo"));
    }
    @Test void detectsInvalidPortFixture() throws Exception { assertTrue(has("invalid-config", "INVALID_CONFIGURED_PORT")); }
    @Test void detectsMissingEnvironmentNamesInFixtureWhenUnset() throws Exception {
        boolean anyAbsent = System.getenv("DATABASE_URL") == null || System.getenv("DATABASE_USER") == null;
        if (anyAbsent) assertTrue(has("missing-env", "MISSING_ENVIRONMENT_VARIABLE"));
        else assertFalse(has("missing-env", "MISSING_ENVIRONMENT_VARIABLE"));
    }
    @SuppressWarnings("try") // the socket only holds the port open
    @Test void detectsPortConflictFixtureUsingObservedBindState() throws Exception {
        try (var occupied = new java.net.ServerSocket(8080)) {
            assertTrue(has("port-conflict", "PORT_CONFLICT"));
        } catch (java.io.IOException alreadyOccupiedOrDenied) {
            assertTrue(has("port-conflict", "PORT_CONFLICT"));
        }
    }
    @Test void detectsMalformedPomFixture() throws Exception { assertTrue(has("malformed-config", "MALFORMED_POM")); }
    @Test void detectsMissingDependencyLogFixture() throws Exception {
        var reports = new LogAnalyzer().analyze(java.nio.file.Files.readString(fixtures.resolve("missing-dependency/error.log")));
        assertTrue(reports.stream().anyMatch(f -> f.ruleId().equals("MISSING_DEPENDENCY")));
    }
    @Test void detectsDatabaseConnectionLogFixtureWithoutOverstatingCertainty() throws Exception {
        var reports = new LogAnalyzer().analyze(java.nio.file.Files.readString(fixtures.resolve("database-failure/error.log")));
        var db = reports.stream().filter(f -> f.ruleId().equals("DATABASE_CONNECTION")).findFirst().orElseThrow();
        assertNotEquals("CONFIRMED", db.confidence());
    }
    @Test void negativeFixtureDoesNotTriggerMismatchOrConfigurationIssues() throws Exception {
        Files.writeString(temp.resolve("pom.xml"), "<project><properties><maven.compiler.release>17</maven.compiler.release></properties></project>");
        assertTrue(new ProjectAnalyzer(new WorkspacePolicy(temp)).configuration("").isEmpty());
    }
}
