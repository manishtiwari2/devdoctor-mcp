# Contributing

1. Use Java 21 and Maven; run `mvn test` before submitting.
2. Keep the core deterministic and read-only. Never add `sh -c`, unbounded file reads, arbitrary URL fetches, or automatic project execution.
3. Each diagnostic rule needs a stable ID, explicit evidence, severity/confidence rationale, actionable recommendation, verification steps, positive and negative fixture tests.
4. Keep MCP schemas bounded and outputs concise. Never log protocol content to stdout.
5. Open an issue for significant behavior/security changes; include OS/JDK, a minimal reproduction, and redacted logs.
