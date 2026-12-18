package dev.devdoctor.log;

import dev.devdoctor.diagnostic.DiagnosticReport;
import dev.devdoctor.security.WorkspacePolicy;
import java.util.*;
import java.util.regex.*;
import org.springframework.stereotype.Service;

@Service
public class LogAnalyzer {
    private record Rule(String id, Pattern pattern, String severity, String confidence, String rootCause) { }
    // Ordered and deterministic. A log signature is evidence of an observed failure, not proof of the underlying cause.
    private static final List<Rule> RULES = List.of(
        new Rule("JAVA_VERSION_MISMATCH", Pattern.compile("UnsupportedClassVersionError|class file version .{0,512} newer", Pattern.CASE_INSENSITIVE), "HIGH", "HIGH", "The runtime rejected bytecode compiled for a newer Java release"),
        new Rule("MISSING_DEPENDENCY", Pattern.compile("ClassNotFoundException|NoClassDefFoundError"), "HIGH", "HIGH", "A required class is absent from the runtime classpath; the missing artifact or packaging cause is not yet confirmed"),
        new Rule("MEMORY_EXHAUSTION", Pattern.compile("OutOfMemoryError"), "HIGH", "HIGH", "The JVM reported exhaustion of an available memory pool"),
        new Rule("PORT_BIND_FAILURE", Pattern.compile("Address already in use|BindException", Pattern.CASE_INSENSITIVE), "HIGH", "MEDIUM", "The process failed to bind an address or port; another listener is a probable but not yet independently verified cause"),
        new Rule("CONNECTION_REFUSED", Pattern.compile("Connection refused", Pattern.CASE_INSENSITIVE), "MEDIUM", "LOW", "A connection attempt was refused; target service availability and address remain unverified"),
        new Rule("SPRING_BEAN_CREATION", Pattern.compile("BeanCreationException|Error creating bean", Pattern.CASE_INSENSITIVE), "HIGH", "MEDIUM", "Spring failed while creating or wiring a bean; inspect the deepest nested cause"),
        new Rule("DATABASE_CONNECTION", Pattern.compile("Communications link failure|could not connect to server|database.{0,512}connection", Pattern.CASE_INSENSITIVE), "HIGH", "LOW", "Logs indicate a database connection problem; credentials, network, service state, and configuration are not distinguished by this signature"),
        new Rule("MAVEN_BUILD_FAILURE", Pattern.compile("BUILD FAILURE|Failed to execute goal", Pattern.CASE_INSENSITIVE), "MEDIUM", "LOW", "Maven reported a build failure; this summary line alone does not establish the root cause")
    );

    public List<DiagnosticReport> analyze(String raw) {
        long started = System.nanoTime();
        if (raw == null || raw.length() > 1_000_000) throw new IllegalArgumentException("Log is required and must not exceed 1 MB");
        String sanitized = WorkspacePolicy.redact(raw);
        Optional<String> deepest = deepestCause(sanitized);
        List<DiagnosticReport> findings = new ArrayList<>();
        for (Rule rule : RULES) {
            Matcher matcher = rule.pattern().matcher(sanitized);
            if (!matcher.find()) continue;
            int start = Math.max(0, matcher.start() - 120), end = Math.min(sanitized.length(), matcher.end() + 240);
            String context = sanitized.substring(start, end).replaceAll("[\\r\\n]+", " ");
            String matched = matcher.group();
            Map<String, Object> evidence = new LinkedHashMap<>();
            evidence.put("matchedText", matched);
            evidence.put("context", context);
            deepest.ifPresent(cause -> evidence.put("deepestCausedByLine", cause));
            findings.add(DiagnosticReport.issue(rule.severity(), rule.confidence(), rule.id(), rule.rootCause(), evidence,
                    List.of("Inspect the earliest and deepest causal exception; verify the related runtime, dependency, service, or configuration before changing anything."),
                    List.of("Repeat the failing operation and confirm the same signature no longer appears.")));
        }
        long elapsedMs = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        return findings.stream().map(report -> report.withDuration(elapsedMs)).toList();
    }

    private static Optional<String> deepestCause(String log) {
        String result = null;
        for (String line : log.split("\\R")) {
            if (line.stripLeading().startsWith("Caused by:")) {
                String trimmed = line.trim();
                result = trimmed.substring(0, Math.min(trimmed.length(), 1000));
            }
        }
        return Optional.ofNullable(result);
    }
}
