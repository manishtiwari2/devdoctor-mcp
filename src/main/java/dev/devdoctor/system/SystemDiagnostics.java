package dev.devdoctor.system;

import dev.devdoctor.security.WorkspacePolicy;
import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class SystemDiagnostics {
    private final WorkspacePolicy workspace;

    public SystemDiagnostics() { this(new WorkspacePolicy()); }

    @Autowired
    public SystemDiagnostics(WorkspacePolicy workspace) { this.workspace = workspace; }

    @FunctionalInterface
    interface AddressResolver { InetAddress[] resolve(String host) throws IOException; }

    public Map<String, Object> environment() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version"));
        m.put("architecture", System.getProperty("os.arch"));
        m.put("availableProcessors", Runtime.getRuntime().availableProcessors());
        Runtime r = Runtime.getRuntime();
        m.put("jvm", System.getProperty("java.version"));
        m.put("javaHome", System.getProperty("java.home"));
        m.put("memoryMaxBytes", r.maxMemory());
        m.put("memoryUsedBytes", r.totalMemory() - r.freeMemory());
        m.put("memoryFreeBytes", r.freeMemory());
        var osBean = ManagementFactory.getOperatingSystemMXBean();
        if (osBean instanceof com.sun.management.OperatingSystemMXBean extended) {
            double load = extended.getCpuLoad();
            m.put("systemCpuLoad", load < 0 ? null : Math.round(load * 1000.0) / 10.0);
            m.put("systemMemoryTotalBytes", extended.getTotalMemorySize());
            m.put("systemMemoryFreeBytes", extended.getFreeMemorySize());
        } else {
            m.put("systemCpuLoad", "UNAVAILABLE");
        }
        Path cwd = Path.of(System.getProperty("user.dir"));
        try {
            FileStore fs = Files.getFileStore(cwd);
            m.put("diskTotalBytes", fs.getTotalSpace());
            m.put("diskUsableBytes", fs.getUsableSpace());
            m.put("workingDirectory", cwd.toRealPath().toString());
            m.put("workingDirectoryReadable", Files.isReadable(cwd));
            m.put("workingDirectoryWritable", Files.isWritable(cwd));
        } catch (IOException e) { m.put("diskCheck", "UNAVAILABLE"); }
        Map<String, Object> presence = new LinkedHashMap<>();
        for (String name : List.of("JAVA_HOME", "MAVEN_HOME", "M2_HOME", "PATH")) presence.put(name, System.getenv(name) != null && !System.getenv(name).isBlank());
        m.put("knownEnvironmentVariablePresence", presence);
        m.put("tools", Map.of("maven", commandVersion("mvn", "-version"), "git", commandVersion("git", "--version")));
        m.put("processes", processes());
        return m;
    }

    public List<Map<String, Object>> processes() {
        List<Map<String, Object>> result = new ArrayList<>();
        ProcessHandle.allProcesses().limit(1000).forEach(p -> {
            if (result.size() >= 40) return;
            ProcessHandle.Info info = p.info();
            String executable = info.command().map(s -> Path.of(s).getFileName().toString()).orElse("unknown");
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("pid", p.pid()); item.put("executable", executable);
            info.startInstant().ifPresent(i -> item.put("startedAt", i.toString()));
            info.totalCpuDuration().ifPresent(d -> item.put("cpuTimeMs", d.toMillis()));
            result.add(item);
        });
        return result;
    }

    public List<Map<String, Object>> ports(List<Integer> ports) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (int port : ports) {
            if (port < 1 || port > 65535) throw new IllegalArgumentException("Port must be 1..65535");
            try (var socket = new java.net.ServerSocket()) {
                socket.setReuseAddress(false); socket.bind(new java.net.InetSocketAddress("127.0.0.1", port));
                result.add(Map.of("port", port, "occupied", false, "evidence", "Loopback bind succeeded"));
            } catch (IOException e) {
                result.add(Map.of("port", port, "occupied", true, "evidence", "Loopback bind failed; process attribution is not available"));
            }
        }
        return result;
    }

    public Map<String, Object> connectivity(String host, int port) {
        return connectivity(host, port, InetAddress::getAllByName);
    }

    Map<String, Object> connectivity(String host, int port, AddressResolver resolver) {
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Port must be 1..65535");
        if (host == null || !(host.equalsIgnoreCase("localhost") || host.equals("127.0.0.1") || host.equals("::1"))) {
            throw new SecurityException("Connectivity is restricted to localhost / loopback");
        }
        final InetAddress[] addresses;
        try { addresses = resolver.resolve(host); }
        catch (IOException ex) { return Map.of("reachable", false, "host", host, "port", port, "reason", "Loopback name resolution failed"); }
        if (addresses == null || addresses.length == 0 || addresses.length > 16 || Arrays.stream(addresses).anyMatch(a -> a == null || !a.isLoopbackAddress())) {
            throw new SecurityException("Resolved destination is not exclusively loopback");
        }
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(addresses[0], port), 1500);
            return Map.of("reachable", true, "host", host, "port", port, "resolvedAddress", addresses[0].getHostAddress());
        } catch (IOException e) {
            return Map.of("reachable", false, "host", host, "port", port, "reason", "Connection failed or timed out", "resolvedAddress", addresses[0].getHostAddress());
        }
    }

    private Map<String, Object> commandVersion(String executable, String arg) {
        boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("windows");
        String searchPath = System.getenv("PATH");
        Optional<Path> launcher = findExecutable(executable + (windows ? ".exe" : ""), searchPath, workspace.root());
        if (launcher.isEmpty()) {
            if (windows && findExecutable(executable + ".cmd", searchPath, workspace.root()).isPresent()) {
                return Map.of("available", true, "reason", "Launcher found; version probe requires a shell");
            }
            return Map.of("available", false, "reason", "not installed or unavailable");
        }
        Process process = null;
        try {
            Path command = launcher.get();
            process = new ProcessBuilder(command.toString(), arg)
                    .directory(command.getParent().toFile()).redirectErrorStream(true).start();
            boolean done = process.waitFor(2, TimeUnit.SECONDS);
            if (!done) { process.destroyForcibly(); return Map.of("available", false, "reason", "timeout"); }
            String text = new String(process.getInputStream().readNBytes(2048), StandardCharsets.UTF_8);
            var version = Pattern.compile("(?:Apache Maven|git version) [0-9][A-Za-z0-9._+-]*").matcher(text);
            return Map.of("available", process.exitValue() == 0, "version", version.find() ? version.group() : "no recognized version output");
        } catch (Exception e) {
            if (process != null) process.destroyForcibly();
            return Map.of("available", false, "reason", "not installed or unavailable");
        }
    }

    static Optional<Path> findExecutable(String name, String searchPath, Path workspaceRoot) {
        if (searchPath == null) return Optional.empty();
        for (String entry : searchPath.split(Pattern.quote(File.pathSeparator))) {
            try {
                Path directory = Path.of(entry.strip().replaceAll("^\"|\"$", ""));
                if (!directory.isAbsolute()) continue;
                Path realDirectory = directory.toRealPath();
                if (realDirectory.startsWith(workspaceRoot)) continue;
                Path executable = realDirectory.resolve(name).toRealPath();
                if (!executable.startsWith(workspaceRoot) && Files.isRegularFile(executable) && Files.isExecutable(executable)) {
                    return Optional.of(executable);
                }
            } catch (IOException | InvalidPathException ignored) {
                // Missing and invalid PATH entries cannot supply an installed executable.
            }
        }
        return Optional.empty();
    }
}
