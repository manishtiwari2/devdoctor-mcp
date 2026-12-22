# Changelog

## 0.1.0
- Added a release download quickstart, troubleshooting guide, issue templates and a compiler lint check.
- Fixed workspace reads through escaping directory symlinks, bounded bytes during reads, and redacted logs before excerpting them.
- Fixed missing-variable checks for secret-related configuration keys, optional defaults, and commented-out properties.
- Made structured tool results JSON objects for MCP 2025-11-25 compatibility and enabled clean STDIO shutdown on client disconnect.
- Preserved sample log fixtures in Git, normalized Maven Wrapper line endings, and granted the release workflow permission to publish artifacts.
- Fixed canonical workspace aliases on macOS, removed deprecated MCP SDK API calls, and validated the hosted Ubuntu, Windows, macOS, and Docker CI jobs.
- Added safe project-root diagnostics, secure XML parsing, local Maven property interpolation, and explicit duplicate-version findings.
- Added deterministic log signatures, deepest `Caused by` evidence extraction with redaction, and evidence-corroborated port conflict rule.
- Added 38 JUnit tests, an 80% JaCoCo verification gate, black-box MCP STDIO smoke checks, cross-platform CI configuration, and a Docker build/smoke workflow.
- Expanded sensitive-value redaction for quoted JSON/YAML assignments, bearer values, URL passwords, and PEM private-key blocks.
- Restricted connectivity probes to approved loopback names, resolved all destination addresses, rejected mixed/non-loopback resolutions, and connected to the already-validated numeric address.
- Replaced abbreviated license text with the canonical Apache License 2.0 text.
