# Contributing

Bug reports, broken-project examples, new diagnostic rules and doc fixes are welcome.

## Set up

You need Git and a Java 21 JDK. Python 3 is needed for the smoke test.

```bash
git clone https://github.com/manishtiwari2/devdoctor-mcp.git
cd devdoctor-mcp
./mvnw verify
```

On Windows PowerShell, use `.\mvnw.cmd` instead of `./mvnw`.

## Check your change

```bash
./mvnw -Plint clean test-compile   # fails on any compiler warning
./mvnw clean verify                # tests and 80% line coverage
python3 scripts/mcp-smoke-test.py  # MCP protocol test; use "python" on Windows
```

CI runs the same checks on every pull request.

### Checking diagnostic results

The Java tests and the packaged MCP smoke test share [golden results](src/test/resources/golden-diagnostics.json). The smoke test checks all eight cases, including missing environment variables in an isolated child process. Both checks substitute the running JDK version and a reserved loopback port, and omit timestamps and elapsed time.

If a diagnostic changes intentionally, review the affected rule, evidence and advice before updating its expected result. Use only synthetic input. Never copy real environment values or private logs into a fixture.

## Rules for code

1. Keep the core deterministic and read-only. Never add `sh -c`, unbounded file reads, arbitrary URL fetches or automatic project execution.
2. Each diagnostic rule needs a stable ID, clear evidence, a reason for its severity and confidence, a recommended action, verification steps, and both positive and negative tests.
3. Keep MCP schemas bounded and outputs short. Never write logs to stdout.

## Pull requests

1. Open an issue first for large behavior or security changes.
2. Branch from `main` and keep one change per pull request.
3. Fill in the pull request template.

Never include secrets or private project data. Report security problems as described in [SECURITY.md](SECURITY.md).
