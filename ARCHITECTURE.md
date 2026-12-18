# Architecture

```mermaid
flowchart LR
 MCP[MCP STDIO tool layer] --> Orchestrator[Diagnostic orchestration]
 Orchestrator --> Collectors[System collectors]
 Orchestrator --> Analyzer[Project analyzers]
 Analyzer --> Rules[Deterministic rules]
 Rules --> Recommendations[Evidence-backed fixes]
 Security[Workspace / input / network policy] -. guards .-> MCP
 Security -. guards .-> Analyzer
```

## Decisions
- Spring Boot provides configuration and dependency injection; the official MCP Java SDK provides MCP protocol and STDIO rather than implementing JSON-RPC manually.
- Domain logic is plain Java services/interfaces, independent of MCP transport. Collectors/analyzers gather facts; deterministic rules interpret evidence; recommendations remain separate.
- Default diagnostics are read-only. No arbitrary command interface exists. Files must canonicalize beneath the configured workspace; logs/config reads are bounded and secret-redacted.
- Confidence is categorical and explainable. `CONFIRMED` is reserved for direct, mutually corroborating observations; unsupported checks are returned as incomplete rather than inferred. `RootCauseEngine` runs injected `DiagnosticRule` implementations over collected findings. The current port rule confirms only when the configured port, actual loopback bind failure, and matching startup log signature agree.

## Tool contract

Successful tool calls return JSON objects as structured content, with the same JSON serialized in the text content. `check_ports` returns a `ports` array inside the object, and `analyze_logs`, `check_configuration`, and `recommend_fix` return a `findings` array inside the object. The STDIO server exits when the client closes standard input.

| MCP tool | Current behavior | Important boundary |
|---|---|---|
| `check_environment` | OS/JVM, JVM memory, system CPU/memory where MXBean supports it, disk/workdir access, Maven/Git versions, bounded process metadata | Does not return environment values or process arguments |
| `detect_project` | Conventional manifests for Maven, Gradle, Node, Python and Docker | Name/manifest detection, not a full ecosystem analyzer |
| `check_dependencies` | Parses declared Maven dependencies and flags duplicate explicit versions | Does not resolve parent/BOM properties or transitive mediation |
| `check_ports` | Loopback bind test for up to 64 ports | Does not reliably attribute owner PID |
| `analyze_logs` | Bounded supplied text; Java/Spring/Maven signatures | No filesystem log path parameter yet; evidence excerpts are redacted |
| `check_configuration` | Secure XML parse, Java target, basic properties/YAML tab and port checks, absent env var names | YAML parsing remains deliberately limited; no secret values |
| `check_connectivity` | TCP connection probe | Loopback destinations only; 1.5-second timeout |
| `diagnose_project` | Aggregates project detection/config/dependency scan and optional supplied log; correlates port/config/bind evidence | Aggregation is currently sequential; the port rule is the first multi-evidence rule |
| `recommend_fix` | Recommendations for supported supplied log patterns | Does not mutate files or stop processes |
| `verify_fix` | Re-runs current project configuration checks | No persistent diagnosis state; caller compares prior finding with current result |

## Boundaries and MVP
MCP tools invoke typed services. System probes use fixed `ProcessBuilder` argument lists with timeouts (never a shell). Project analyzers inspect filenames/text only and do not trigger build plugins. Connectivity currently permits loopback targets only to avoid an SSRF-capable arbitrary network probe. Process metadata is bounded and omits command-line arguments. The process and OS MXBean information available varies by JDK/OS/container.
