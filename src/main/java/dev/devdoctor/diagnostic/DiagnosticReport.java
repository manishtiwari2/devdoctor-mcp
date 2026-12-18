package dev.devdoctor.diagnostic;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record DiagnosticReport(String status, String severity, String confidence, String ruleId,
                               String rootCause, Map<String,Object> evidence,
                               List<String> recommendations, List<String> verificationSteps,
                               Instant timestamp, long durationMs, List<String> incompleteChecks) {
    public static DiagnosticReport issue(String severity, String confidence, String rule, String cause,
                                         Map<String,Object> evidence, List<String> fixes, List<String> verify) {
        return new DiagnosticReport("ISSUE_DETECTED", severity, confidence, rule, cause, evidence,
                fixes, verify, Instant.now(), 0L, List.of());
    }
    public static DiagnosticReport ok(String message, Map<String,Object> evidence) {
        return new DiagnosticReport("HEALTHY", "INFO", "HIGH", "NO_KNOWN_ISSUE", message, evidence,
                List.of(), List.of("Repeat the check after relevant changes"), Instant.now(), 0L, List.of());
    }
    public DiagnosticReport withDuration(long elapsedMs) {
        return new DiagnosticReport(status, severity, confidence, ruleId, rootCause, evidence,
                recommendations, verificationSteps, timestamp, Math.max(0L, elapsedMs), incompleteChecks);
    }
}
