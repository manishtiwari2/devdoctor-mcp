package dev.devdoctor.diagnostic;

import org.junit.jupiter.api.Test;
import java.util.Map;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class DiagnosticReportTest {
    @Test void createsHealthyAndIssueReportsWithTimestampsAndEvidence() {
        var healthy = DiagnosticReport.ok("all clear", Map.of("checks", 2));
        assertEquals("HEALTHY", healthy.status()); assertNotNull(healthy.timestamp());
        var issue = DiagnosticReport.issue("HIGH", "CONFIRMED", "RULE_X", "evidenced", Map.of("seen", true), List.of("fix"), List.of("verify"));
        assertEquals("RULE_X", issue.ruleId()); assertEquals(Boolean.TRUE, issue.evidence().get("seen"));
        assertEquals(10L, issue.withDuration(10).durationMs());
    }
}
