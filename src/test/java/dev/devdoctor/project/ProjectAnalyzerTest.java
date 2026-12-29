package dev.devdoctor.project;

import dev.devdoctor.security.WorkspacePolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

class ProjectAnalyzerTest {
    @TempDir Path root;
    private ProjectAnalyzer analyzer() { return new ProjectAnalyzer(new WorkspacePolicy(root)); }
    private void write(String path, String text) throws Exception {
        Path file = root.resolve(path); Files.createDirectories(file.getParent()); Files.writeString(file, text);
    }

    @Test void detectsTargetAboveCurrentJdkAndMissingVariableWithoutReadingValue() throws Exception {
        write("pom.xml", "<project><properties><maven.compiler.release>"+(Runtime.version().feature()+1)+"</maven.compiler.release></properties></project>");
        write("src/main/resources/application.properties", "spring.datasource.url=${DEVDOC_TEST_REQUIRED_UNSET_4F17}");
        var findings = analyzer().configuration("");
        assertTrue(findings.stream().anyMatch(f -> f.ruleId().equals("JAVA_VERSION_MISMATCH")));
        var missing = findings.stream().filter(f -> f.ruleId().equals("MISSING_ENVIRONMENT_VARIABLE")).findFirst().orElseThrow();
        assertTrue(missing.evidence().toString().contains("DEVDOC_TEST_REQUIRED_UNSET_4F17"));
        assertFalse(missing.evidence().toString().contains("secret value"));
    }

    @Test void flagsMalformedXmlAndInvalidConfiguredPort() throws Exception {
        write("pom.xml", "<project><dependencies>");
        write("src/main/resources/application.properties", "server.port=not-a-port");
        var findings = analyzer().configuration("");
        assertTrue(findings.stream().anyMatch(f -> f.ruleId().equals("MALFORMED_POM")));
        assertTrue(findings.stream().anyMatch(f -> f.ruleId().equals("INVALID_CONFIGURED_PORT")));
    }

    @Test void detectsRequiredSecretVariableNamesWhileIgnoringDefaultsAndComments() throws Exception {
        write("src/main/resources/application.properties", """
                spring.datasource.password=${DEVDOC_TEST_REQUIRED_PASSWORD_4F17}
                spring.datasource.url=${DEVDOC_TEST_OPTIONAL_URL_4F17:localhost}
                # ignored=${DEVDOC_TEST_COMMENT_4F17}
                """);
        var missing = analyzer().configuration("").stream()
                .filter(f -> f.ruleId().equals("MISSING_ENVIRONMENT_VARIABLE")).findFirst().orElseThrow();
        assertEquals(java.util.List.of("DEVDOC_TEST_REQUIRED_PASSWORD_4F17"), missing.evidence().get("missingVariableNames"));
        assertFalse(missing.evidence().toString().contains("localhost"));
    }

    @Test void dependencyScanReportsExplicitDuplicateVersions() throws Exception {
        write("pom.xml", "<project><dependencies>"+
                "<dependency><groupId>x</groupId><artifactId>y</artifactId><version>1.0</version></dependency>"+
                "<dependency><groupId>x</groupId><artifactId>y</artifactId><version>2.0</version></dependency>"+
                "</dependencies></project>");
        assertTrue(analyzer().dependencies("").get("duplicateArtifactVersions").toString().contains("x:y"));
    }

    @Test void resolvesLocalPomVersionPropertiesButReportsUnresolvedReferences() throws Exception {
        write("pom.xml", "<project><properties><dep.version>3.1</dep.version></properties><dependencies>"+
                "<dependency><groupId>x</groupId><artifactId>y</artifactId><version>${dep.version}</version></dependency>"+
                "<dependency><groupId>x</groupId><artifactId>z</artifactId><version>${not.defined}</version></dependency>"+
                "</dependencies></project>");
        var result = analyzer().dependencies("");
        assertTrue(result.get("declaredDependencies").toString().contains("x:y:3.1"));
        assertTrue(result.get("unresolvedVersionExpressions").toString().contains("not.defined"));
    }

    @Test void rejectsExternalEntityPomAsMalformedAndReportsNoExternalDisclosure() throws Exception {
        write("pom.xml", "<!DOCTYPE project [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><project>&x;</project>");
        var findings = analyzer().configuration("");
        assertTrue(findings.stream().anyMatch(f -> f.ruleId().equals("MALFORMED_POM")));
        assertFalse(findings.toString().contains("root:"));
    }

    @Test void boundsPropertyExpansionAndRedactsSecretPropertyReferences() throws Exception {
        write("pom.xml", """
                <project><properties><db.password>synthetic-secret</db.password>
                <expanding>${expanding}${expanding}${expanding}${expanding}</expanding></properties>
                <dependencies>
                <dependency><groupId>x</groupId><artifactId>y</artifactId><version>${db.password}</version></dependency>
                <dependency><groupId>x</groupId><artifactId>z</artifactId><version>${expanding}</version></dependency>
                </dependencies></project>
                """);
        var result = analyzer().dependencies("");
        assertFalse(result.toString().contains("synthetic-secret"));
        assertTrue(result.get("unresolvedVersionExpressions").toString().contains("${expanding}"));
        assertTrue(result.toString().length() < 5000);
    }

    @Test void reportsYamlTabsAndAcceptsAWellFormedPomWithoutFalseFinding() throws Exception {
        write("pom.xml", "<project><properties><java.version>17</java.version></properties></project>");
        write("src/main/resources/application.yaml", "spring:\n\tapplication:\n    name: demo\n");
        var findings = analyzer().configuration("");
        assertTrue(findings.stream().anyMatch(f -> f.ruleId().equals("INVALID_YAML_INDENTATION")));
        assertFalse(findings.stream().anyMatch(f -> f.ruleId().equals("MALFORMED_POM")));
    }

    @Test void detectsOccupiedAndOutOfRangeApplicationPorts() throws Exception {
        try (var socket = new java.net.ServerSocket(0)) {
            write("src/main/resources/application.properties", "server.port=" + socket.getLocalPort());
            assertTrue(analyzer().configuration("").stream().anyMatch(f -> f.ruleId().equals("PORT_CONFLICT")));
        }
        write("src/main/resources/application.properties", "server.port=70000");
        assertTrue(analyzer().configuration("").stream().anyMatch(f -> f.ruleId().equals("INVALID_CONFIGURED_PORT")));
    }

    @Test void detectsNestedYamlPortsInYmlAndYamlFiles() throws Exception {
        for (String filename : java.util.List.of("application.yml", "src/main/resources/application.yaml")) {
            write(filename, """
                    server: # top-level server configuration
                      address: 127.0.0.1
                      port: 70000 # outside TCP range
                    """);
            var invalid = analyzer().configuration("").stream()
                    .filter(f -> f.ruleId().equals("INVALID_CONFIGURED_PORT")).findFirst().orElseThrow();
            assertEquals(filename, invalid.evidence().get("file"));
            assertEquals(70000, invalid.evidence().get("configuredPort"));
            write(filename, "server:\n    port: not-a-port");
            assertTrue(analyzer().configuration("").stream().anyMatch(f -> f.ruleId().equals("INVALID_CONFIGURED_PORT")));
            Files.delete(root.resolve(filename));
        }
    }

    @Test void detectsOccupiedNestedAndDottedYamlPorts() throws Exception {
        try (var socket = new java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))) {
            for (String yaml : java.util.List.of("server:\n  port: ", "server.port: ")) {
                write("application.yaml", yaml + socket.getLocalPort());
                var occupied = analyzer().configuration("").stream()
                        .filter(f -> f.ruleId().equals("PORT_CONFLICT")).findFirst().orElseThrow();
                assertEquals(socket.getLocalPort(), occupied.evidence().get("configuredPort"));
                assertEquals("application.yaml", occupied.evidence().get("file"));
            }
        }
    }

    @Test void ignoresUnrelatedNestedYamlPortKeys() throws Exception {
        write("application.yml", """
                other:
                  server:
                    port: 70000
                server:
                  ssl:
                    port: 70000
                management:
                  port: 70000
                """);
        assertTrue(analyzer().configuration("").isEmpty());
    }

    @Test void detectsMissingNestedYamlPortPlaceholderWithoutInvalidPortFinding() throws Exception {
        write("application.yml", "server:\n  port: ${DEVDOC_TEST_YAML_PORT_UNSET_4F17}\n");
        var findings = analyzer().configuration("");
        assertEquals(1, findings.size());
        assertEquals("MISSING_ENVIRONMENT_VARIABLE", findings.getFirst().ruleId());
        assertEquals(java.util.List.of("DEVDOC_TEST_YAML_PORT_UNSET_4F17"), findings.getFirst().evidence().get("missingVariableNames"));
    }

    @Test void retainsDottedYamlInvalidPortDetection() throws Exception {
        write("application.yml", "server.port: 70000");
        assertTrue(analyzer().configuration("").stream().anyMatch(f -> f.ruleId().equals("INVALID_CONFIGURED_PORT")));
    }

    @Test void rejectsProjectFileSymlinkEscape() throws Exception {
        Path outside = Files.createTempFile("outside-pom", ".xml");
        try { Files.createSymbolicLink(root.resolve("pom.xml"), outside); }
        catch (UnsupportedOperationException | java.io.IOException | SecurityException unavailable) {
            org.junit.jupiter.api.Assumptions.abort("Symbolic links unavailable for this OS/user");
        }
        assertTrue(analyzer().configuration("").isEmpty(), "symlinked project manifests must be ignored, not read");
        assertEquals(Boolean.FALSE, analyzer().dependencies("").get("supported"));
    }
}
