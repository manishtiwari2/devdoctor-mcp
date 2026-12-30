package dev.devdoctor.project;

import dev.devdoctor.security.WorkspacePolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.Map;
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

    @Test void resolvesNestedCompilerReleaseBeforeComparingWithTheRunningJdk() throws Exception {
        int running = Runtime.version().feature();
        write("pom.xml", """
                <project><properties>
                  <maven.compiler.release>${java.release}</maven.compiler.release>
                  <java.release>${jdk.major}</java.release>
                  <jdk.major>%d</jdk.major>
                  <java.version>17</java.version>
                </properties></project>
                """.formatted(running + 1));
        var findings = analyzer().configuration("");
        assertEquals(1, findings.size());
        assertEquals("JAVA_VERSION_MISMATCH", findings.getFirst().ruleId());
        assertEquals(Map.of("configuredJava", running + 1, "runtimeJava", running), findings.getFirst().evidence());
    }

    @Test void usesProjectPropertiesEvenWhenAProfileComesFirst() throws Exception {
        write("pom.xml", """
                <project>
                  <profiles><profile><id>other</id>
                    <properties><dep.version>1</dep.version></properties>
                  </profile></profiles>
                  <properties>
                    <maven.compiler.release>99</maven.compiler.release>
                    <dep.version>2</dep.version>
                  </properties>
                  <dependencies><dependency>
                    <groupId>x</groupId><artifactId>y</artifactId><version>${dep.version}</version>
                  </dependency></dependencies>
                </project>
                """);
        var findings = analyzer().configuration("");
        assertEquals(1, findings.size());
        assertEquals("JAVA_VERSION_MISMATCH", findings.getFirst().ruleId());
        assertEquals(java.util.List.of("x:y:2"), analyzer().dependencies("").get("declaredDependencies"));
    }

    @Test void acceptsCompatibleDirectAndInterpolatedCompilerTargets() throws Exception {
        write("pom.xml", "<project><properties><maven.compiler.source>17</maven.compiler.source></properties></project>");
        assertTrue(analyzer().configuration("").isEmpty());
        write("pom.xml", """
                <project><properties>
                  <maven.compiler.source>${level}</maven.compiler.source>
                  <level>%d</level>
                  <java.version>99</java.version>
                </properties></project>
                """.formatted(Runtime.version().feature()));
        assertTrue(analyzer().configuration("").isEmpty());
    }

    @Test void reportsUnresolvedCompilerTargetsWithoutEchoingPomValues() throws Exception {
        for (String value : new String[] { "${missing}", "${loop}", "${build.password}", "${large}", "x".repeat(5000) }) {
            write("pom.xml", """
                    <project><properties>
                      <java.version>%s</java.version>
                      <loop>${loop}</loop>
                      <build.password>99</build.password>
                      <large>%s</large>
                    </properties></project>
                    """.formatted(value, "synthetic-marker".repeat(400)));
            var findings = analyzer().configuration("");
            assertEquals(1, findings.size());
            assertEquals("UNRESOLVED_JAVA_TARGET", findings.getFirst().ruleId());
            assertEquals(Map.of("file", "pom.xml", "property", "java.version"), findings.getFirst().evidence());
            assertFalse(findings.toString().contains("synthetic-marker"));
            assertTrue(findings.toString().length() < 1000);
        }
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
