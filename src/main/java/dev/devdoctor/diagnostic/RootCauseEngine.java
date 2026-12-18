package dev.devdoctor.diagnostic;

import java.util.*;
import org.springframework.stereotype.Service;

/** Runs registered deterministic rules over already-collected evidence; it performs no probes itself. */
@Service
public class RootCauseEngine {
    private final List<DiagnosticRule> rules;
    public RootCauseEngine(List<DiagnosticRule> rules) {
        this.rules = List.copyOf(rules);
    }
    public List<DiagnosticReport> diagnose(List<DiagnosticReport> configuration, List<DiagnosticReport> logs) {
        List<DiagnosticReport> results = new ArrayList<>();
        for (DiagnosticRule rule : rules) results.addAll(rule.evaluate(configuration, logs));
        return List.copyOf(results);
    }
}
