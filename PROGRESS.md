# Progress

## Repository verification (2026-12-18)

- [x] Ran a clean Java 21 Maven Wrapper verification after fixing the issues found in review. All 42 tests passed with no failures, errors, or skips. JaCoCo line coverage was 295/345 (85.51%), above the 80% threshold.
- [x] Passed the packaged JAR's black-box MCP smoke test for all ten tools and the workspace traversal, non-loopback, fractional-port, evidence-corroboration, and STDIO shutdown checks.
- [x] Fixed escaping directory symlink reads, bounded file reads, secret redaction before log excerpting, missing-variable checks, object-shaped MCP results, STDIO shutdown, and repository packaging issues.
- [x] Fixed canonical workspace aliases on macOS and the Docker smoke test's isolated loopback listener. GitHub Actions passed on Ubuntu, Windows, macOS, and Docker ([CI run](https://github.com/manishtiwari2/devdoctor-mcp/actions/runs/50258740504)).

## Implemented and validated in this workspace
- [x] Inspected empty workspace; Java 21 runtime available; initial Maven installation absent and system javac was Java 11. Downloaded Maven 3.9.9 and a temporary Java 21 JDK for actual local verification (not included in repository).
- [x] Reviewed official MCP Java SDK docs and Spring Boot system requirements; project currently pins Spring Boot 4.2.0 (official current stable line at verification time) and official MCP Java SDK BOM 2.1.0 (the stable BOM shown in official SDK quickstart). Version selection was based on official docs at build time and must be checked before release.
- [x] Initialized Git; wrote project docs and CI/release/issue templates, and replaced the earlier abbreviated license with the canonical full Apache-2.0 text. `SECURITY.md` now explains private vulnerability reporting; the repository owner still needs to enable GitHub Private Vulnerability Reporting after creating the remote repository.
- [x] Implemented Spring DI services, MCP SDK STDIO server and all ten tool names; MCP initialize, discovery and each tool call manually exercised over JSON-RPC. Spring banner disabled to preserve protocol stdout.
- [x] Implemented workspace-root canonical path/symlink policy, bounded file reads, and expanded best-effort secret redaction for quoted JSON/YAML keys, bearer values, URL passwords and PEM private-key blocks; secure XML parser with DOCTYPE/external entities disabled.
- [x] Implemented project type detection; Maven static dependency declarations, local POM property interpolation, unresolved-version reporting, and explicit duplicate-version checks; Java target, malformed POM, missing environment-variable names, invalid properties/server port, YAML tab checks, and loopback configured-port checks. No environment secret values are read.
- [x] Implemented OS/JVM, CPU/memory data where supported by the JDK MXBean, disk/workdir access, Maven/Git probes, bounded process metadata without arguments, port bind checks, loopback-only connectivity that validates every resolved address and connects to the validated numeric address, and starter Java/Spring/Maven log signatures.
- [x] Implemented structured MCP result content and per-tool input/output schemas; diagnosis reports record measured elapsed milliseconds. A `DiagnosticRule`/`RootCauseEngine` API provides deterministic rule evaluation, with a port-conflict rule that requires configured-port, live bind-test, and log evidence before returning CONFIRMED. Log analysis now uses deterministic rule order and extracts/redacts deepest `Caused by` evidence. STDIO logging/banner configuration preserves stdout for JSON-RPC.
- [x] Added Maven Wrapper, CI/release workflows, example fixtures, and 38 focused JUnit tests covering positive/negative fixtures, traversal/symlink, unsafe XML, configuration, ports, connectivity, log redaction and analyzer behavior; a black-box MCP JSON-RPC smoke script checks initialization, discovery, all tools, and rejected path/network inputs.
- [x] Ran `./mvnw verify` on Java 21: BUILD SUCCESS; 38 tests, 0 failures/errors/skips; JaCoCo line coverage 287/338 = 84.9%; JaCoCo verify threshold 80% passes; executable Spring Boot JAR packaged. The black-box protocol script also passed all 10 tools, traversal and non-loopback rejection checks, and an evidence-corroborated port-conflict diagnosis.
- [x] Manually tested MCP initialize, tools/list and successful tools/call for all 10 tools over STDIO JSON-RPC after schema updates and elapsed-time reporting changes; no non-JSON stdout detected.

## Incomplete / not production-ready
- [ ] Cover the remaining entrypoint and MCP transport branches. The in-process STDIO test brings local JaCoCo line coverage to 365/395 (92.4%) on Java 21.
- [ ] Full collectors remain incomplete: installed runtime inventory, required process ownership attribution for ports, richer Windows/macOS/Linux-specific probes, and process performance sampling.
- [ ] Maven analysis is static only; it does not calculate effective POM, parent/BOM properties, or transitive mediation. Gradle/Node/Python/Docker are detected but not substantively analyzed.
- [ ] Log rules remain a starter signature set; full Spring/Maven signature coverage and database failure subtype analysis remain incomplete. Deepest `Caused by` evidence is extracted and secret-redacted. A deterministic port-conflict rule now requires config + actual bind + log evidence to mark the combined diagnosis CONFIRMED; other root-cause rules still need corroboration.
- [x] The in-process JUnit STDIO test covers initialization, tool discovery and both successful and invalid calls to `analyze_logs`. It checks text and structured responses alongside the packaged JSON-RPC smoke test in CI.
- [ ] Verify the server with MCP Inspector and a named desktop client.
- [ ] The requested 8 fixture categories are present, and representative Java mismatch, malformed POM, missing dependencies, Maven duplicate version, invalid port, missing variable, port occupation and database/connectivity cases can be demonstrated. End-to-end golden result tests are still incomplete.
- [x] The Docker build and container STDIO smoke job passed in hosted CI. Docker only inspects mounted/container-visible files and container resources, not the host.
- [ ] No benchmark of latency/false positives/false negatives, parallel orchestration or cache exists. Hosted CI has validated Ubuntu, Windows, and macOS.
- [ ] Security review remains necessary. Diagnostics are read-only, connectivity remains loopback-only, and no destructive actions exist. Treat this as an advanced MVP, not production-ready software.
