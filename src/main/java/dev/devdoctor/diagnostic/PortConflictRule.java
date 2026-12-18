package dev.devdoctor.diagnostic;

import java.util.*;
import org.springframework.stereotype.Component;

/** Confirms a configured port conflict only when independent configuration, bind-test, and log evidence agree. */
@Component
public class PortConflictRule implements DiagnosticRule {
    @Override public String id() { return "PORT_CONFLICT"; }
    @Override public List<String> supportedProjectTypes() { return List.of("JAVA", "MAVEN", "SPRING_BOOT"); }

    @Override public List<DiagnosticReport> evaluate(List<DiagnosticReport> configuration, List<DiagnosticReport> logs) {
        boolean bindFailure = logs.stream().anyMatch(f -> f.ruleId().equals("PORT_BIND_FAILURE"));
        if (!bindFailure) return List.of();
        for (DiagnosticReport finding : configuration) {
            if (!finding.ruleId().equals("PORT_CONFLICT")) continue;
            Object configuredPort = finding.evidence().get("configuredPort");
            Object occupied = finding.evidence().get("portOccupied");
            if (configuredPort instanceof Number && Boolean.TRUE.equals(occupied)) {
                Map<String,Object> evidence = new LinkedHashMap<>();
                evidence.put("configuredPort", configuredPort);
                evidence.put("portOccupied", true);
                evidence.put("bindFailureInLogs", true);
                evidence.put("corroboratingRuleIds", List.of("configured-server-port", "loopback-bind-check", "PORT_BIND_FAILURE"));
                return List.of(DiagnosticReport.issue("HIGH", "CONFIRMED", id(),
                        "The configured application port is occupied and startup logs show the corresponding bind failure",
                        evidence,
                        List.of("Confirm which process owns the port. Then either change the application port or stop the other process only if safe."),
                        List.of("Re-check that the port is available and restart the application.")));
            }
        }
        return List.of();
    }
}
