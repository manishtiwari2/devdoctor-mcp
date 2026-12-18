package dev.devdoctor.system;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import java.io.File;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

class SystemDiagnosticsTest {
    @Test void onlyResolvesAbsoluteInstalledExecutablesOutsideWorkspace(@TempDir Path temp) throws Exception {
        Path workspace = Files.createDirectory(temp.resolve("workspace")).toRealPath();
        Path installed = Files.createDirectory(temp.resolve("installed")).toRealPath();
        String name = "git" + (System.getProperty("os.name").startsWith("Windows") ? ".exe" : "");
        Path inWorkspace = Files.writeString(workspace.resolve(name), "fixture");
        Path installedTool = Files.writeString(installed.resolve(name), "fixture");
        inWorkspace.toFile().setExecutable(true);
        installedTool.toFile().setExecutable(true);
        assertTrue(SystemDiagnostics.findExecutable(name, "." + File.pathSeparator + workspace, workspace).isEmpty());
        assertEquals(installedTool.toRealPath(), SystemDiagnostics.findExecutable(name,
                workspace + File.pathSeparator + installed, workspace).orElseThrow());
    }
    @Test void exposesSystemFactsAndBoundedProcessMetadata() {
        var d = new SystemDiagnostics(); var env = d.environment();
        assertTrue(env.containsKey("os")); assertTrue(env.containsKey("memoryUsedBytes"));
        assertTrue(((List<?>)env.get("processes")).size() <= 40);
        assertFalse(env.toString().contains(System.getenv().getOrDefault("PATH", "__absent__")));
    }
    @Test void checksPortOccupancyAndValidatesRange() throws Exception {
        var d = new SystemDiagnostics();
        try (var occupied = new ServerSocket(0)) {
            int port = occupied.getLocalPort();
            assertEquals(Boolean.TRUE, d.ports(List.of(port)).getFirst().get("occupied"));
        }
        assertThrows(IllegalArgumentException.class, () -> d.ports(List.of(0)));
    }
    @Test void detectsAvailablePortAndUnreachableLoopbackService() throws Exception {
        var d = new SystemDiagnostics(); int port;
        try (var reservation = new ServerSocket(0)) { port = reservation.getLocalPort(); }
        assertEquals(Boolean.FALSE, d.ports(List.of(port)).getFirst().get("occupied"));
        assertEquals(Boolean.FALSE, d.connectivity("127.0.0.1", port).get("reachable"));
    }
    @Test void rejectsMixedLoopbackAndPublicDnsAnswersBeforeConnecting() throws Exception {
        var d = new SystemDiagnostics();
        assertThrows(SecurityException.class, () -> d.connectivity("localhost", 443, host -> new java.net.InetAddress[]{
                java.net.InetAddress.getByName("127.0.0.1"), java.net.InetAddress.getByName("203.0.113.10")}));
    }
    @Test void usesResolvedNumericLoopbackAddressAndDoesNotResolveOtherHosts() throws Exception {
        var d = new SystemDiagnostics(); var calls = new java.util.concurrent.atomic.AtomicInteger();
        assertThrows(SecurityException.class, () -> d.connectivity("example.com", 80, host -> { calls.incrementAndGet(); return new java.net.InetAddress[0]; }));
        assertEquals(0, calls.get());
        try(var listener = new ServerSocket(0)) {
            var result = d.connectivity("127.0.0.1", listener.getLocalPort(), host -> { calls.incrementAndGet(); return new java.net.InetAddress[]{java.net.InetAddress.getByName("127.0.0.1")}; });
            assertEquals(Boolean.TRUE, result.get("reachable"));
        }
        assertEquals(1, calls.get());
    }
    @Test void restrictsNetworkToLoopbackAndChecksReachableService() throws Exception {
        var d = new SystemDiagnostics();
        assertThrows(SecurityException.class, () -> d.connectivity("example.com", 443));
        try(var listener = new ServerSocket(0)) {
            var result = d.connectivity("127.0.0.1", listener.getLocalPort());
            assertEquals(Boolean.TRUE, result.get("reachable"));
        }
        assertThrows(IllegalArgumentException.class, () -> d.connectivity("localhost", 65536));
    }
}
