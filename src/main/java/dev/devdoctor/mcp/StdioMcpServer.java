package dev.devdoctor.mcp;

import dev.devdoctor.project.*;
import dev.devdoctor.system.SystemDiagnostics;
import dev.devdoctor.log.LogAnalyzer;
import dev.devdoctor.security.WorkspacePolicy;
import dev.devdoctor.diagnostic.RootCauseEngine;
import dev.devdoctor.diagnostic.DiagnosticReport;
import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class StdioMcpServer {
    private final ProjectDetector detector; private final ProjectAnalyzer analyzer; private final SystemDiagnostics system;
    private final LogAnalyzer logs; private final WorkspacePolicy policy; private final RootCauseEngine rootCauses;
    public StdioMcpServer(ProjectDetector detector, ProjectAnalyzer analyzer, SystemDiagnostics system, LogAnalyzer logs, WorkspacePolicy policy, RootCauseEngine rootCauses) {
        this.detector=detector;this.analyzer=analyzer;this.system=system;this.logs=logs;this.policy=policy;this.rootCauses=rootCauses;
    }
    public void run() {
        var server = start(new StdioServerTransportProvider(McpJsonDefaults.getMapper()));
        Runtime.getRuntime().addShutdownHook(new Thread(server::close));
        // The SDK owns the STDIO worker threads and releases them when stdin closes.
    }

    McpSyncServer start(StdioServerTransportProvider transport) {
        // Run the SDK schema check in register so failures use the same envelope as handler errors.
        var builder = McpServer.sync(transport).validateToolInputs(false).serverInfo("devdoctor-mcp","0.1.0").capabilities(McpSchema.ServerCapabilities.builder().tools(true).build());
        register(builder,"check_environment","Inspect OS, JVM, memory, disk, Maven and Git availability",Map.of(),a->system.environment());
        register(builder,"detect_project","Identify project technology from conventional manifest files",pathSchema(),a->detector.detect(path(a)));
        register(builder,"check_dependencies","Statically inspect Maven declared dependencies; never execute builds",pathSchema(),a->analyzer.dependencies(path(a)));
        register(builder,"check_ports","Test whether specified TCP ports can be bound on loopback",Map.of("ports",Map.of("type","array","maxItems",64,"items",Map.of("type","integer","minimum",1,"maximum",65535))),a->Map.of("ports",system.ports(ints(a.get("ports")))));
        register(builder,"analyze_logs","Extract known Java, Spring and Maven failures from supplied bounded log text",Map.of("log",Map.of("type","string","maxLength",1000000)),a->Map.of("findings",logs.analyze(string(a,"log"))));
        register(builder,"check_configuration","Check project configuration and evident Java/port issues",pathSchema(),a->Map.of("findings",analyzer.configuration(path(a))));
        register(builder,"check_connectivity","Test TCP connectivity to localhost only; external hosts are rejected",Map.of("host",Map.of("type","string","maxLength",253),"port",Map.of("type","integer","minimum",1,"maximum",65535)),a->system.connectivity(string(a,"host"),((Number)a.get("port")).intValue()));
        Map<String,Object> diagnoseSchema=new LinkedHashMap<>(pathSchema());diagnoseSchema.put("log",Map.of("type","string","maxLength",1000000,"description","Optional startup/build log used only as supporting evidence"));
        register(builder,"diagnose_project","Aggregate project/configuration evidence and optionally corroborate findings with supplied logs",diagnoseSchema,a->{long started=System.nanoTime();String p=path(a);Object project=detector.detect(p);List<DiagnosticReport> findings=analyzer.configuration(p);List<DiagnosticReport> logFindings=a.containsKey("log")?logs.analyze(string(a,"log")):List.of();Object deps=analyzer.dependencies(p);return Map.of("project",project,"configurationFindings",findings,"logFindings",logFindings,"rootCauses",rootCauses.diagnose(findings,logFindings),"dependencies",deps,"durationMs",java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started),"timestamp",java.time.Instant.now().toString());});
        register(builder,"recommend_fix","Return evidence-based recommendations from supplied log evidence",Map.of("log",Map.of("type","string","maxLength",1000000)),a->Map.of("findings",logs.analyze(string(a,"log"))));
        register(builder,"verify_fix","Repeat project configuration checks to see whether prior findings persist",pathSchema(),a->{var f=analyzer.configuration(path(a));return Map.of("resolved",f.isEmpty(),"remainingFindings",f);});
        return builder.build();
    }
    private interface Handler { Object call(Map<String,Object> args) throws Exception; }
    private void register(McpServer.SyncSpecification<?> builder,String name,String description,Map<String,Object> properties,Handler handler) {
        Map<String,Object> schema=new LinkedHashMap<>(); schema.put("type","object");schema.put("properties",properties);schema.put("additionalProperties",false);
        List<String> required = switch (name) {
            case "check_ports" -> List.of("ports");
            case "analyze_logs", "recommend_fix" -> List.of("log");
            case "check_connectivity" -> List.of("host", "port");
            default -> List.of();
        };
        if (!required.isEmpty()) schema.put("required", required);
        Map<String,Object> outputSchema=Map.of("type","object");
        builder.toolCall(McpSchema.Tool.builder(name,schema).description(description).outputSchema(outputSchema).build(),(exchange,request)->{
            try {
                Map<String,Object> args = request.arguments() == null ? Map.of() : request.arguments();
                if (!McpJsonDefaults.getSchemaValidator().validate(schema, args).valid()) {
                    return invalidArguments();
                }
                Object result = handler.call(args);
                return McpSchema.CallToolResult.builder().content(List.of(McpSchema.TextContent.builder(McpJsonDefaults.getMapper().writeValueAsString(result)).build()))
                        .structuredContent(result).build();
            } catch (SecurityException e) {
                return name.equals("check_connectivity")
                        ? failure("CONNECTIVITY_DENIED", "Connectivity checks are limited to loopback addresses.")
                        : failure("WORKSPACE_DENIED", "Access is restricted to the authorized workspace.");
            } catch (IllegalArgumentException e) {
                return invalidArguments();
            } catch (Exception e) {
                return failure("DIAGNOSTIC_FAILED", "The diagnostic could not be completed.");
            }
        });
    }

    private static McpSchema.CallToolResult invalidArguments() {
        return failure("INVALID_ARGUMENT", "Check the tool arguments against the input schema.");
    }

    private static McpSchema.CallToolResult failure(String code, String message) {
        // Exception and validator messages can include local paths or raw input.
        return McpSchema.CallToolResult.builder().isError(true)
                .content(List.of(McpSchema.TextContent.builder("Diagnostic failed: " + message).build()))
                .structuredContent(Map.of("error", Map.of("code", code, "message", message)))
                .build();
    }

    private static Map<String,Object> pathSchema(){return Map.of("path",Map.of("type","string","description","Optional path relative to the authorized workspace root"));}
    private static String path(Map<String,Object>a){return Objects.toString(a.getOrDefault("path",""));}
    private static String string(Map<String,Object>a,String k){Object v=a.get(k);if(!(v instanceof String s)||s.length()>1_000_000)throw new IllegalArgumentException(k+" must be a bounded string");return s;}
    private static List<Integer> ints(Object o){if(!(o instanceof List<?> l)||l.size()>64)throw new IllegalArgumentException("ports must be an array of at most 64 ports");return l.stream().map(v->{if(!(v instanceof Number n))throw new IllegalArgumentException("port must be an integer");return n.intValue();}).toList();}
}
