# DevDoctor MCP

**Ask your coding assistant why your Java project fails, and get an answer backed by evidence.**

[![CI](https://github.com/manishtiwari2/devdoctor-mcp/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/manishtiwari2/devdoctor-mcp/actions/workflows/ci.yml) [![License: Apache 2.0](https://img.shields.io/badge/license-Apache%202.0-blue.svg)](LICENSE) ![Java 21](https://img.shields.io/badge/java-21-orange.svg)

DevDoctor is a local [MCP](https://modelcontextprotocol.io) server for Java and Maven projects. It checks build, configuration, log and port problems. It reads your project but never builds, runs or changes it.

<!--
Demo: record a 15-30 second GIF and save it as docs/assets/demo.gif.
1. Open examples/broken/java-mismatch in your MCP client with DevDoctor connected.
2. Ask: "Diagnose this project and show the evidence."
3. Record until the JAVA_VERSION_MISMATCH finding appears (ScreenToGif, Kap or Peek).
4. Replace this comment with: ![DevDoctor finding a Java version mismatch](docs/assets/demo.gif)
-->

## Install

You need a [Java 21 JDK](https://adoptium.net/temurin/releases/?version=21) or newer. Check with `java -version`.

```bash
curl -fLo "$HOME/devdoctor-mcp-0.1.0.jar" https://github.com/manishtiwari2/devdoctor-mcp/releases/download/v0.1.0/devdoctor-mcp-0.1.0.jar
```

In Windows PowerShell, type `curl.exe` instead of `curl`.

## Quickstart

**1. Connect your client.** For Claude Code, run this in the project you want to diagnose:

```bash
claude mcp add devdoctor -- java -jar "$HOME/devdoctor-mcp-0.1.0.jar"
```

For other clients that use the `mcpServers` format:

```json
{
  "mcpServers": {
    "devdoctor": {
      "command": "java",
      "args": ["-jar", "/absolute/path/to/devdoctor-mcp-0.1.0.jar"],
      "env": { "DEVDOC_WORKSPACE": "/absolute/path/to/your/project" }
    }
  }
}
```

Use absolute paths. On Windows, write them with forward slashes, such as `C:/projects/my-app`.

**2. Ask your assistant:**

> Diagnose this project and explain the evidence behind each issue.

**3. Read the result.** For a project that targets a newer Java than you run, `check_configuration` returns:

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

The response identifies the observed mismatch and provides a concrete way to verify the fix. No broken project at hand? Clone this repository and try the [sample projects](examples/README.md).

## Troubleshooting

| Problem | Fix |
| --- | --- |
| `UnsupportedClassVersionError` | Your client starts an old Java. Install Java 21 and use the full path to its `java` as `command`. |
| `Unable to access jarfile` | The JAR path is wrong or relative. Use the absolute path. |
| Server stops at start with `UnsatisfiedDependencyException` for `workspacePolicy` | `DEVDOC_WORKSPACE` points to a folder that does not exist. Fix the path. |
| `Path is outside the authorized workspace` | Set `DEVDOC_WORKSPACE` to a folder that contains the project. |
| `java -jar` shows nothing and waits | This is normal. The server waits for an MCP client on standard input. |
| `./mvnw` fails to run the build | Set `JAVA_HOME` to a Java 21 JDK. The first run needs internet to download Maven. On Linux, install `curl` or `wget`, and `unzip`. |
| `python3` not found on Windows | Use `python scripts/mcp-smoke-test.py`. |
| Docker container exits or cannot connect | Start Docker, and keep the `-i` flag. |

## Settings

Both settings are optional environment variables. DevDoctor does not read `.env` files.

| Variable | Default | Meaning |
| --- | --- | --- |
| `DEVDOC_WORKSPACE` | Server's working folder | The only folder DevDoctor may read |
| `DEVDOC_MCP_STDIO` | `true` | Set to `false` to start without the MCP server (for development) |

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

## Build from source

You need Git and a Java 21 JDK. The Maven Wrapper downloads Maven for you.

```bash
git clone https://github.com/manishtiwari2/devdoctor-mcp.git
cd devdoctor-mcp
./mvnw verify
```

On Windows PowerShell, run `.\mvnw.cmd verify`. The JAR is written to `target/devdoctor-mcp-0.1.0.jar`.

## Run with Docker

Build from source first, then build the image.

```bash
docker build -t devdoctor-mcp:local .
docker run --rm -i -v "/absolute/path/to/your/project:/workspace:ro" devdoctor-mcp:local
```

An MCP client can launch the container with the same `docker run` arguments. The container sees only the mounted project and its own system and network.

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
