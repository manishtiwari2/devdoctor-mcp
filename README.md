# DevDoctor MCP

DevDoctor MCP is a local, read-only diagnostic server that gathers real machine/project evidence and reports likely causes with explicit confidence. It does not run builds or arbitrary shell commands, edit files, kill processes, or expose secret environment values.

## Status

Working early MVP, not production-ready. The Java 21 build, 42-test suite, core evidence-based checks, and all ten STDIO MCP tools have been exercised. See [PROGRESS.md](PROGRESS.md) for measured validation and remaining gaps.

## Requirements
Java 21 JDK (not just a JRE); the included Maven Wrapper downloads Maven 3.9.9. The automated build and STDIO smoke tests pass on Linux, macOS, Windows, and the Linux Docker image.

## Build and launch
```sh
./mvnw test
./mvnw package
java -jar target/devdoctor-mcp-0.1.0-SNAPSHOT.jar
```
STDIO is the transport: standard output is reserved for MCP JSON-RPC; diagnostics/logging go to standard error. Set `DEVDOC_WORKSPACE` to the authorized project root (defaults to the process working directory).

MCP client example:
```json
{"mcpServers":{"devdoctor":{"command":"java","args":["-jar","/absolute/path/devdoctor-mcp-0.1.0-SNAPSHOT.jar"],"env":{"DEVDOC_WORKSPACE":"/path/to/project"}}}}
```

## Tools
`check_environment`, `detect_project`, `check_dependencies`, `check_ports`, `analyze_logs`, `check_configuration`, `check_connectivity`, `diagnose_project`, `recommend_fix`, and `verify_fix`. Tool inputs are validated and project paths are bounded by the configured workspace. Connectivity is limited to loopback addresses by default. Tool-specific behavior and limitations are in [ARCHITECTURE.md](ARCHITECTURE.md).

## Security and scope
Treat all scanned repositories and logs as untrusted. DevDoctor never evaluates project scripts, Maven plugins, or shell commands. Findings are evidence-based indicators, not proof unless direct evidence supports `CONFIRMED`. System process/port visibility varies by OS and permissions. Docker diagnoses the container, not its host.

## Contributing
See [CONTRIBUTING.md](CONTRIBUTING.md); new analyzers should have deterministic fixtures, negative tests, and evidence-based confidence.

Apache-2.0; see [LICENSE](LICENSE).
