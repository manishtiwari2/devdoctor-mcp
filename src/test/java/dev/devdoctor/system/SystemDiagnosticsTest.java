package dev.devdoctor.system;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.net.ServerSocket;
import java.util.List;

class SystemDiagnosticsTest {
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
