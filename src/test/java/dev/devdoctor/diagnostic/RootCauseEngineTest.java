package dev.devdoctor.diagnostic;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class RootCauseEngineTest {
    private final RootCauseEngine engine = new RootCauseEngine(List.of(new PortConflictRule()));
    @Test void confirmsPortConflictOnlyWhenIndependentEvidenceMatches() {
        var config = DiagnosticReport.issue("HIGH", "HIGH", "PORT_CONFLICT", "occupied", Map.of("configuredPort", 8080, "portOccupied", true), List.of("change"), List.of("verify"));
        var log = DiagnosticReport.issue("HIGH", "MEDIUM", "PORT_BIND_FAILURE", "bind", Map.of("matchedText", "BindException"), List.of("inspect"), List.of("retry"));
        var findings = engine.diagnose(List.of(config), List.of(log));
        assertEquals(1, findings.size()); assertEquals("CONFIRMED", findings.getFirst().confidence());
        assertEquals(8080, findings.getFirst().evidence().get("configuredPort"));
    }
    @Test void doesNotConfirmFromOnlyOnePieceOrMismatchedEvidence() {
        var config = DiagnosticReport.issue("HIGH", "HIGH", "PORT_CONFLICT", "occupied", Map.of("configuredPort", 8080, "portOccupied", true), List.of(), List.of());
        assertTrue(engine.diagnose(List.of(config), List.of()).isEmpty());
        var noOccupied = DiagnosticReport.issue("HIGH", "HIGH", "PORT_CONFLICT", "unknown", Map.of("configuredPort", 8080, "portOccupied", false), List.of(), List.of());
        var log = DiagnosticReport.issue("HIGH", "MEDIUM", "PORT_BIND_FAILURE", "bind", Map.of(), List.of(), List.of());
        assertTrue(engine.diagnose(List.of(noOccupied), List.of(log)).isEmpty());
    }
}
