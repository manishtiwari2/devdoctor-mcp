#!/usr/bin/env python3
"""Black-box MCP STDIO protocol smoke test for the packaged executable JAR."""
import json
import os
import queue
import subprocess
import threading
import tempfile
import socket
import time
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
VERSION = ET.parse(ROOT / "pom.xml").getroot().findtext("{*}version")
JAR = ROOT / "target" / f"devdoctor-mcp-{VERSION}.jar"
EXPECTED = {
    "check_environment", "detect_project", "check_dependencies", "check_ports",
    "analyze_logs", "check_configuration", "check_connectivity", "diagnose_project",
    "recommend_fix", "verify_fix",
}


def main():
    if not JAR.is_file():
        raise SystemExit(f"Executable JAR missing: {JAR}; run ./mvnw package first")
    env = os.environ.copy()
    env["DEVDOC_WORKSPACE"] = str(ROOT)
    if os.environ.get("DEVDOC_SMOKE_DOCKER") == "1":
        # The corroboration test opens a host loopback listener, so the Linux CI container shares that network.
        command = ["docker", "run", "--rm", "-i", "--network", "host", "-v", f"{ROOT}:/workspace", "-e", "DEVDOC_WORKSPACE=/workspace", "devdoctor-mcp:ci"]
    else:
        java_home = env.get("JAVA_HOME")
        java = Path(java_home) / "bin" / ("java.exe" if os.name == "nt" else "java") if java_home else None
        command = [str(java) if java and java.is_file() else "java", "-jar", str(JAR)]
        with tempfile.TemporaryDirectory(prefix=".devdoctor-launch-", dir=ROOT) as folder:
            (Path(folder) / "application.properties").write_text(
                "spring.config.import=file:./nonexistent-devdoctor-config.properties\n"
                "spring.main.banner-mode=console\n", encoding="utf-8")
            startup = subprocess.run(command, cwd=folder, env=env, input="", text=True,
                                     capture_output=True, timeout=20)
            assert startup.returncode == 0, startup.stderr
            assert not startup.stdout, "workspace configuration must not pollute STDIO"
        print("PASS untrusted launch-directory configuration isolation")
    proc = subprocess.Popen(command, cwd=ROOT, env=env,
                            stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                            text=True, bufsize=1)
    lines = queue.Queue()
    errors = []

    def read_stdout():
        try:
            for line in proc.stdout:
                lines.put(line)
        finally:
            lines.put(None)

    def read_stderr():
        for line in proc.stderr:
            errors.append(line.rstrip())
            if len(errors) > 100:
                del errors[:50]

    threading.Thread(target=read_stdout, daemon=True).start()
    threading.Thread(target=read_stderr, daemon=True).start()
    request_id = 0

    def request(method, params):
        nonlocal request_id
        request_id += 1
        current = request_id
        proc.stdin.write(json.dumps({"jsonrpc": "2.0", "id": current, "method": method, "params": params}) + "\n")
        proc.stdin.flush()
        deadline = time.monotonic() + 8
        while time.monotonic() < deadline:
            try:
                line = lines.get(timeout=max(0.05, deadline - time.monotonic()))
            except queue.Empty:
                break
            if line is None:
                break
            message = json.loads(line)
            if message.get("id") == current:
                if "error" in message:
                    raise AssertionError(f"{method} returned protocol error: {message['error']}")
                return message.get("result", {})
        raise AssertionError(f"Timed out waiting for {method}; stderr tail={errors[-15:]}")

    try:
        initialized = request("initialize", {
            "protocolVersion": "2025-11-25", "capabilities": {},
            "clientInfo": {"name": "devdoctor-smoke-test", "version": "1"},
        })
        assert initialized.get("serverInfo", {}).get("name") == "devdoctor-mcp"
        proc.stdin.write(json.dumps({"jsonrpc": "2.0", "method": "notifications/initialized", "params": {}}) + "\n")
        proc.stdin.flush()
        listed = request("tools/list", {})
        tools = {tool["name"]: tool for tool in listed.get("tools", [])}
        assert set(tools) == EXPECTED, f"unexpected tools: {set(tools)}"
        assert all(tool["outputSchema"].get("type") == "object" for tool in tools.values())

        sample_args = {
            "check_environment": {},
            "detect_project": {"path": "examples/broken/java-mismatch"},
            "check_dependencies": {"path": "examples/broken/dependency-conflict"},
            "check_ports": {"ports": [65534]},
            "analyze_logs": {"log": "java.lang.NoClassDefFoundError: com.example.Missing"},
            "check_configuration": {"path": "examples/broken/java-mismatch"},
            "check_connectivity": {"host": "127.0.0.1", "port": 65534},
            "diagnose_project": {"path": "examples/broken/java-mismatch"},
            "recommend_fix": {"log": "java.lang.UnsupportedClassVersionError: class file version newer"},
            "verify_fix": {"path": "examples/broken/java-mismatch"},
        }
        for name in sorted(EXPECTED):
            result = request("tools/call", {"name": name, "arguments": sample_args[name]})
            assert result.get("isError") is not True, f"{name} failed: {result}"
            assert isinstance(result.get("structuredContent"), dict), f"{name} omitted object structuredContent"
            assert json.loads(result["content"][0]["text"]) == result["structuredContent"]
            print(f"PASS tool call {name}")

        failures = [
            ("detect_project", {"path": "../outside"}, "WORKSPACE_DENIED"),
            ("check_connectivity", {"host": "example.com", "port": 443}, "CONNECTIVITY_DENIED"),
            ("check_ports", {"ports": [12.7]}, "INVALID_ARGUMENT"),
            ("check_ports", {"ports": [65536]}, "INVALID_ARGUMENT"),
            ("analyze_logs", {"log": "x" * 1_000_001}, "INVALID_ARGUMENT"),
            ("check_ports", {"ports": "secret-marker"}, "INVALID_ARGUMENT"),
            ("check_ports", {}, "INVALID_ARGUMENT"),
            ("detect_project", {"extra": "secret-marker"}, "INVALID_ARGUMENT"),
            ("detect_project", {"path": "missing-secret-marker"}, "DIAGNOSTIC_FAILED"),
        ]
        for name, arguments, code in failures:
            result = request("tools/call", {"name": name, "arguments": arguments})
            assert result.get("isError") is True, f"{name} should reject invalid input"
            error = result["structuredContent"]["error"]
            assert error["code"] == code, error
            assert 0 < len(error["message"]) < 200
            assert result["content"][0]["text"] == "Diagnostic failed: " + error["message"]
            assert all(value not in json.dumps(result) for value in (str(ROOT), "../outside", "secret-marker"))
            print(f"PASS {name} {code}")

        # Cross-check independent project config + loopback bind + startup-log evidence.
        with socket.socket() as listener, tempfile.TemporaryDirectory(prefix=".devdoctor-smoke-", dir=ROOT) as folder:
            listener.bind(("127.0.0.1", 0)); listener.listen(1); port = listener.getsockname()[1]
            project = Path(folder)
            (project / "pom.xml").write_text("<project><properties><maven.compiler.release>21</maven.compiler.release></properties></project>")
            resources = project / "src" / "main" / "resources"; resources.mkdir(parents=True)
            (resources / "application.properties").write_text(f"server.port={port}\n")
            relative = os.path.relpath(project, ROOT)
            result = request("tools/call", {"name": "diagnose_project", "arguments": {
                "path": relative, "log": "java.net.BindException: Address already in use"}})
            causes = result.get("structuredContent", {}).get("rootCauses", [])
            assert any(c.get("ruleId") == "PORT_CONFLICT" and c.get("confidence") == "CONFIRMED" for c in causes), causes
        print("PASS evidence-corroborated port root cause")
        proc.stdin.close()
        assert proc.wait(timeout=10) == 0, "server should exit cleanly when stdin closes"
        print("PASS clean STDIO shutdown")
    finally:
        if proc.poll() is None:
            proc.terminate()
            try:
                proc.wait(timeout=3)
            except subprocess.TimeoutExpired:
                proc.kill()
                proc.wait(timeout=3)


if __name__ == "__main__":
    main()
