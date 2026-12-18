package dev.devdoctor.project;
import dev.devdoctor.security.WorkspacePolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;
class ProjectDetectorTest {
 @TempDir Path temp;
 @Test void detectsMavenAndDocker() throws Exception {Files.createFile(temp.resolve("pom.xml"));Files.createFile(temp.resolve("Dockerfile"));var d=new ProjectDetector(new WorkspacePolicy(temp));assertEquals(java.util.List.of("MAVEN","DOCKER"),d.detect("").get("projectTypes"));}
}
