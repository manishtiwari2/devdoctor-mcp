package dev.devdoctor.project;

import dev.devdoctor.security.WorkspacePolicy;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class ProjectDetector {
    private final WorkspacePolicy policy;
    public ProjectDetector(WorkspacePolicy policy) { this.policy = policy; }
    public Map<String,Object> detect(String requested) throws IOException {
        Path dir = policy.resolve(requested);
        if (!Files.isDirectory(dir)) throw new IOException("Project path is not a directory");
        Map<String,Object> result = new LinkedHashMap<>();
        List<String> indicators = new ArrayList<>();
        for (String file : List.of("pom.xml","build.gradle","build.gradle.kts","package.json","requirements.txt","pyproject.toml","Dockerfile","docker-compose.yml","compose.yaml"))
            if (Files.isRegularFile(dir.resolve(file), LinkOption.NOFOLLOW_LINKS)) indicators.add(file);
        result.put("projectPath", dir.toString()); result.put("indicators", indicators);
        result.put("projectTypes", types(indicators));
        result.put("javaFiles", Files.exists(dir.resolve("src/main/java")));
        return result;
    }
    private List<String> types(List<String> f) {
        List<String> types = new ArrayList<>();
        if(f.contains("pom.xml")) types.add("MAVEN");
        if(f.contains("build.gradle")||f.contains("build.gradle.kts")) types.add("GRADLE");
        if(f.contains("package.json")) types.add("NODE");
        if(f.contains("requirements.txt")||f.contains("pyproject.toml")) types.add("PYTHON");
        if(f.contains("Dockerfile")||f.contains("docker-compose.yml")||f.contains("compose.yaml")) types.add("DOCKER");
        return types;
    }
}
