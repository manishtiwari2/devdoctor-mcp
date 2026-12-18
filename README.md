# DevDoctor MCP

[![CI](https://github.com/manishtiwari2/devdoctor-mcp/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/manishtiwari2/devdoctor-mcp/actions/workflows/ci.yml) · [Apache 2.0](LICENSE)

**Evidence-based development diagnostics for MCP-enabled coding assistants.**

DevDoctor MCP is a local diagnostic server that helps developers investigate build failures, runtime problems, dependency conflicts, and configuration errors. It collects observable evidence from the development environment and returns structured findings with severity, confidence, recommended actions, and verification steps.

Built with Java 21, Spring Boot, and the official Model Context Protocol (MCP) Java SDK. The current MVP focuses on Java and Maven projects.

## Features

- **Environment inspection** — report JVM, operating system, memory, disk, available development tools, and bounded process metadata.
- **Project diagnostics** — detect project types, inspect declared Maven dependencies, identify Java version mismatches, and flag configuration problems.
- **Log analysis** — recognize common Java, Spring, and Maven error signatures, extract causal evidence, and redact sensitive values.
- **Network diagnostics** — check local TCP port availability and loopback service connectivity.
- **Evidence-backed recommendations** — correlate independent observations and return actionable fixes with explicit confidence levels.

## Quick start

### 1. Build from source

Install a Java 21 JDK and the GitHub CLI (`gh`). The included Maven Wrapper downloads Maven 3.9.9.

```bash
gh repo clone manishtiwari2/devdoctor-mcp
cd devdoctor-mcp
./mvnw verify
```

On Windows, run the following from the repository root.

```powershell
.\mvnw.cmd verify
```

The build generates an executable JAR at `target/devdoctor-mcp-0.1.0-SNAPSHOT.jar`.

### 2. Connect an MCP client

Configure the client to launch the JAR using the STDIO transport. For clients that support the `mcpServers` configuration format, use the following example.

```json
{
  "mcpServers": {
    "devdoctor": {
      "command": "java",
      "args": ["-jar", "/absolute/path/to/devdoctor-mcp/target/devdoctor-mcp-0.1.0-SNAPSHOT.jar"],
      "env": {
        "DEVDOC_WORKSPACE": "/absolute/path/to/your/project"
      }
    }
  }
}
```

Replace the example paths with absolute paths on your machine. On Windows, JSON paths can use forward slashes, such as `C:/projects/my-app`. `DEVDOC_WORKSPACE` defines the authorized project root and defaults to the server's working directory.

The server communicates over standard input and output, with application logging directed to standard error. The MCP client manages the server process and discovers its tools automatically.

### 3. Run your first diagnosis

Ask your coding assistant to **diagnose this project and explain the evidence behind each reported issue**. It can invoke `diagnose_project` to aggregate project detection, configuration findings, dependency declarations, and optional supplied logs.

## Example diagnostic

The repository includes intentionally broken projects for demonstrating supported diagnostics. Set `DEVDOC_WORKSPACE` to the cloned repository and call `check_configuration` with the Java version mismatch fixture.

```json
{
  "name": "check_configuration",
  "arguments": {
    "path": "examples/broken/java-mismatch"
  }
}
```

Selected fields from an actual response generated on Java 21 are shown below.

```json
{
  "findings": [
    {
      "status": "ISSUE_DETECTED",
      "severity": "HIGH",
      "confidence": "CONFIRMED",
      "ruleId": "JAVA_VERSION_MISMATCH",
      "rootCause": "Project compiler target exceeds the running JDK",
      "evidence": {
        "runtimeJava": 21,
        "configuredJava": 99
      },
      "recommendations": [
        "Use a JDK at least as new as the configured target, or lower the target."
      ],
      "verificationSteps": [
        "Re-run compilation using the intended JDK."
      ]
    }
  ]
}
```

The response identifies the observed mismatch and provides a concrete way to verify the fix. Explore the other [diagnostic fixtures](examples/README.md) for configuration, dependency, log, and port scenarios.

## Available MCP tools

| Tool | Arguments | Purpose |
| --- | --- | --- |
| `check_environment` | None | Inspect host runtime and resource information |
| `detect_project` | `path` (optional) | Identify conventional project manifests |
| `check_dependencies` | `path` (optional) | Inspect declared Maven dependencies and explicit version conflicts |
| `check_ports` | `ports` | Check whether up to 64 TCP ports are available on loopback |
| `analyze_logs` | `log` | Extract recognized error signatures and causal evidence |
| `check_configuration` | `path` (optional) | Inspect Java targets, Maven XML, environment references, and basic server configuration |
| `check_connectivity` | `host`, `port` | Probe a loopback TCP service |
| `diagnose_project` | `path` (optional), `log` (optional) | Aggregate project evidence and correlate supported findings |
| `recommend_fix` | `log` | Return recommendations for supported log patterns |
| `verify_fix` | `path` (optional) | Re-run project configuration checks after a change |

Project paths default to the authorized workspace root. Successful calls return JSON structured content and equivalent JSON text content. See the [tool contract](ARCHITECTURE.md#tool-contract) for detailed behavior and limitations.

## Run with Docker

Build the executable JAR first, then build the image.

```bash
docker build -t devdoctor-mcp:local .
docker run --rm -i -v "/absolute/path/to/your/project:/workspace:ro" devdoctor-mcp:local
```

An MCP client can launch the container using the same `docker run` arguments. The container inspects the mounted project and container-visible environment and network resources. Use `-i` to preserve the STDIO transport.

## Development and verification

Run the full unit test, coverage, and packaging checks, followed by the black-box MCP protocol smoke test. Python 3 is required for the smoke test.

```bash
./mvnw clean verify
python3 scripts/mcp-smoke-test.py
```

GitHub Actions verifies Java 21 builds and MCP tool behavior on Ubuntu, Windows, and macOS. A dedicated Linux job builds the Docker image and exercises the server inside it.

The current development milestone has **42 passing unit tests**, **85.51% measured line coverage**, and passing protocol smoke checks for all ten MCP tools. See [verification results](PROGRESS.md) and [CI runs](https://github.com/manishtiwari2/devdoctor-mcp/actions/workflows/ci.yml).

## Security and project scope

DevDoctor is designed for read-only diagnostics. Project access is constrained to the canonical authorized workspace, file and log reads are bounded, and network probes are restricted to loopback destinations. Recommendations and verification steps are intended for developer review and action.

The current result confidence levels reflect the available evidence. The MVP uses static Maven dependency analysis, basic configuration checks, and a limited set of log signatures. Project-type detection includes Gradle, Node.js, Python, and Docker. Deeper ecosystem diagnostics and production-readiness work are tracked in the [roadmap](ROADMAP.md). Secret redaction is best-effort, so share redacted reproduction data when reporting issues.

## Project documentation

| Resource | Description |
| --- | --- |
| [Architecture](ARCHITECTURE.md) | Component design, tool contracts, and diagnostic boundaries |
| [Roadmap](ROADMAP.md) | Planned improvements and project direction |
| [Progress](PROGRESS.md) | Verified implementation status and remaining limitations |
| [Changelog](CHANGELOG.md) | Development changes and fixes |
| [Security policy](SECURITY.md) | Vulnerability reporting and diagnostic security boundaries |

## Contributing

Contributions involving reproducible diagnostic cases, analyzer improvements, documentation, and tests are welcome. See [CONTRIBUTING.md](CONTRIBUTING.md) for development and submission guidelines.

## License

DevDoctor MCP is licensed under the [Apache License 2.0](LICENSE).
