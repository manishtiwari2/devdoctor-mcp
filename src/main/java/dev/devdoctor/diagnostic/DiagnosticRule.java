package dev.devdoctor.diagnostic;

import java.util.List;

/** A deterministic, evidence-based root-cause rule. Implementations must not infer absent evidence. */
public interface DiagnosticRule {
    String id();
    List<String> supportedProjectTypes();
    List<DiagnosticReport> evaluate(List<DiagnosticReport> configurationFindings, List<DiagnosticReport> logFindings);
}
