package dev.devdoctor.project;

import dev.devdoctor.security.WorkspacePolicy;
import dev.devdoctor.diagnostic.DiagnosticReport;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.stereotype.Service;
import org.w3c.dom.*;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

@Service
public class ProjectAnalyzer {
    private static final int MAX_EXPANDED_VERSION_LENGTH = 4096;
    private final WorkspacePolicy policy;
    public ProjectAnalyzer(WorkspacePolicy policy) { this.policy = policy; }

    public List<DiagnosticReport> configuration(String requested) throws IOException {
        long started = System.nanoTime();
        Path dir = policy.resolve(requested);
        if (!Files.isDirectory(dir)) throw new IOException("Project path is not a directory");
        List<DiagnosticReport> findings = new ArrayList<>();
        Path pom = dir.resolve("pom.xml");
        if (Files.isRegularFile(pom, LinkOption.NOFOLLOW_LINKS)) {
            String xml = policy.readText(pom, 300_000);
            Document doc = parseXml(xml);
            if (doc == null) findings.add(issue("HIGH", "HIGH", "MALFORMED_POM", "pom.xml is not well-formed XML", Map.of("file", "pom.xml"), "Correct the pom.xml syntax without enabling external entities.", "Validate the POM model with Maven."));
            else {
                String target = firstText(doc, "maven.compiler.release", "maven.compiler.source", "java.version");
                if (target != null && target.matches("\\d{1,2}")) {
                    int configured = Integer.parseInt(target), running = Runtime.version().feature();
                    if (configured > running) findings.add(issue("HIGH", "CONFIRMED", "JAVA_VERSION_MISMATCH", "Project compiler target exceeds the running JDK", Map.of("configuredJava", configured, "runtimeJava", running), "Use a JDK at least as new as the configured target, or lower the target.", "Re-run compilation using the intended JDK."));
                }
            }
        }

        Path props = dir.resolve("src/main/resources/application.properties");
        if (Files.isRegularFile(props, LinkOption.NOFOLLOW_LINKS)) {
            String text = policy.readConfigurationText(props, 100_000);
            Properties p = new Properties();
            try { p.load(new StringReader(text)); }
            catch (IllegalArgumentException ex) { findings.add(issue("MEDIUM", "MEDIUM", "INVALID_PROPERTIES", "application.properties contains an invalid escape sequence", Map.of("file", "src/main/resources/application.properties"), "Correct malformed property escapes.", "Reload the application configuration.")); }
            String portText = p.getProperty("server.port");
            if (portText != null && !portText.contains("${")) {
                try {
                    int port = Integer.parseInt(portText.trim());
                    if (port < 1 || port > 65535) findings.add(issue("MEDIUM", "HIGH", "INVALID_CONFIGURED_PORT", "Configured server.port is outside the TCP port range", Map.of("configuredPort", port), "Set server.port to an integer from 1 to 65535.", "Restart and confirm the application binds successfully."));
                    else if (isOccupied(port)) findings.add(issue("HIGH", "HIGH", "PORT_CONFLICT", "Configured application port is occupied on loopback", Map.of("configuredPort", port, "portOccupied", true), "Inspect the owning process before stopping it, or choose a different server.port.", "Verify the configured port is free and restart the application."));
                } catch (NumberFormatException ex) { findings.add(issue("MEDIUM", "HIGH", "INVALID_CONFIGURED_PORT", "Configured server.port is not an integer", Map.of("file", "src/main/resources/application.properties"), "Set server.port to an integer from 1 to 65535.", "Restart and confirm the application binds successfully.")); }
            }
            String propertyValues = String.join("\n", p.stringPropertyNames().stream().sorted().map(p::getProperty).toList());
            addMissingEnvironmentFindings(propertyValues, findings, "src/main/resources/application.properties");
        }

        for (String rel : List.of("application.yml", "application.yaml", "src/main/resources/application.yml", "src/main/resources/application.yaml")) {
            Path yaml = dir.resolve(rel);
            if (!Files.isRegularFile(yaml, LinkOption.NOFOLLOW_LINKS)) continue;
            String text = policy.readConfigurationText(yaml, 100_000);
            if (text.contains("\t")) findings.add(issue("MEDIUM", "HIGH", "INVALID_YAML_INDENTATION", "YAML configuration contains a tab character", Map.of("file", rel), "Replace YAML indentation tabs with spaces.", "Start the application and confirm configuration parsing succeeds."));
            String portText = yamlServerPort(text);
            if (portText != null && !portText.startsWith("${")) {
                try {
                    int port = Integer.parseInt(portText);
                    if (port < 1 || port > 65535) findings.add(issue("MEDIUM", "HIGH", "INVALID_CONFIGURED_PORT", "Configured server.port is outside the TCP port range", Map.of("file", rel, "configuredPort", port), "Set server.port to an integer from 1 to 65535.", "Restart and confirm the application binds successfully."));
                    else if (isOccupied(port)) findings.add(issue("HIGH", "HIGH", "PORT_CONFLICT", "Configured application port is occupied on loopback", Map.of("file", rel, "configuredPort", port, "portOccupied", true), "Inspect the owning process before stopping it, or choose a different server.port.", "Verify the configured port is free and restart the application."));
                } catch (NumberFormatException ex) { findings.add(issue("MEDIUM", "HIGH", "INVALID_CONFIGURED_PORT", "Configured server.port is not an integer", Map.of("file", rel), "Set server.port to an integer from 1 to 65535.", "Restart and confirm the application binds successfully.")); }
            }
            addMissingEnvironmentFindings(text, findings, rel);
        }
        long elapsedMs = java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        return findings.stream().map(f -> f.withDuration(elapsedMs)).toList();
    }

    public Map<String, Object> dependencies(String requested) throws IOException {
        Path pom = policy.resolve(requested).resolve("pom.xml");
        if (!Files.isRegularFile(pom, LinkOption.NOFOLLOW_LINKS)) return Map.of("supported", false, "message", "No Maven pom.xml found; no build or dependency resolution is run");
        Document doc = parseXml(policy.readText(pom, 300_000));
        if (doc == null) return Map.of("supported", false, "malformedPom", true, "message", "Cannot safely inspect malformed pom.xml");
        Map<String,String> properties = readProperties(doc);
        NodeList nodes = doc.getElementsByTagName("dependency");
        List<String> deps = new ArrayList<>(); List<String> unresolved = new ArrayList<>();
        Map<String, Set<String>> versions = new TreeMap<>();
        for (int i = 0; i < nodes.getLength() && deps.size() < 500; i++) {
            Element e = (Element) nodes.item(i);
            String group = childText(e, "groupId"), artifact = childText(e, "artifactId"), version = childText(e, "version");
            if (group == null || artifact == null) continue;
            String resolvedVersion = version == null ? null : resolveProperties(version, properties);
            boolean unresolvedVersion = resolvedVersion != null && (resolvedVersion.contains("${") || resolvedVersion.contains("[REDACTED]") || resolvedVersion.equals("<version exceeds inspection limit>"));
            if (unresolvedVersion) unresolved.add(group + ":" + artifact + ":" + resolvedVersion);
            String coordinate = group + ":" + artifact + ":" + Objects.toString(resolvedVersion, "<managed-or-unspecified>");
            deps.add(coordinate);
            if (resolvedVersion != null && !unresolvedVersion) versions.computeIfAbsent(group + ":" + artifact, k -> new TreeSet<>()).add(resolvedVersion);
        }
        List<String> duplicates = versions.entrySet().stream().filter(e -> e.getValue().size() > 1).map(e -> e.getKey() + " versions=" + e.getValue()).toList();
        return Map.of("supported", true, "dependencyCount", deps.size(), "declaredDependencies", deps, "duplicateArtifactVersions", duplicates, "unresolvedVersionExpressions", unresolved,
                "analysis", duplicates.isEmpty() ? "No conflicting resolved explicit versions found among scanned declarations" : "Conflicting explicit versions are declared for the same artifact",
                "limitations", "Static single-POM scan; parent POMs, imported BOMs and transitive Maven mediation are not evaluated");
    }

    // Deliberately limited to top-level block mappings and direct server children.
    // Indentation prevents unrelated port keys (including server.ssl.port) from matching.
    private static String yamlServerPort(String text) {
        Pattern dotted = Pattern.compile("server\\.port\\s*:\\s*([^\\s#]+)");
        Pattern server = Pattern.compile("server\\s*:\\s*(?:#.*)?");
        Pattern nested = Pattern.compile("port\\s*:\\s*([^\\s#]+)");
        int rootIndent = -1, childIndent = -1;
        boolean inServer = false;
        for (String line : text.split("\\R")) {
            String content = line.stripLeading();
            if (content.isBlank() || content.startsWith("#")) continue;
            if (content.equals("---") || content.equals("...") || content.startsWith("%")) {
                rootIndent = -1;
                inServer = false;
                continue;
            }
            int indent = line.length() - content.length();
            if (rootIndent < 0) rootIndent = indent;
            if (indent == rootIndent) {
                Matcher port = dotted.matcher(content);
                if (port.lookingAt()) return port.group(1);
                inServer = server.matcher(content.stripTrailing()).matches();
                childIndent = -1;
            } else if (inServer && indent > rootIndent) {
                if (childIndent < 0 || indent < childIndent) childIndent = indent;
                if (indent == childIndent) {
                    Matcher port = nested.matcher(content);
                    if (port.lookingAt()) return port.group(1);
                }
            }
        }
        return null;
    }

    private void addMissingEnvironmentFindings(String text, List<DiagnosticReport> findings, String file) {
        Matcher m = Pattern.compile("\\$\\{([A-Z][A-Z0-9_]*)}").matcher(text);
        List<String> absent = new ArrayList<>();
        while (m.find()) if (System.getenv(m.group(1)) == null && !absent.contains(m.group(1))) absent.add(m.group(1));
        if (!absent.isEmpty()) findings.add(issue("MEDIUM", "HIGH", "MISSING_ENVIRONMENT_VARIABLE", "Configuration references environment variables that are not set", Map.of("file", file, "missingVariableNames", absent), "Set the required variable names in the application environment; DevDoctor does not inspect or disclose values.", "Re-run the check after supplying the required variables."));
    }

    private static boolean isOccupied(int port) {
        try (var socket = new java.net.ServerSocket()) { socket.setReuseAddress(false); socket.bind(new java.net.InetSocketAddress("127.0.0.1", port)); return false; }
        catch (IOException ex) { return true; }
    }
    private static DiagnosticReport issue(String sev, String confidence, String id, String cause, Map<String,Object> evidence, String fix, String verify) {
        return DiagnosticReport.issue(sev, confidence, id, cause, evidence, List.of(fix), List.of(verify));
    }
    private static Map<String,String> readProperties(Document doc) {
        Map<String,String> values = new HashMap<>();
        NodeList containers = doc.getElementsByTagName("properties");
        if (containers.getLength() == 0) return values;
        NodeList children = containers.item(0).getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child instanceof Element element) {
                String name = element.getTagName();
                values.put(name, WorkspacePolicy.isSensitiveKey(name) ? "[REDACTED]" : element.getTextContent().trim());
            }
        }
        return values;
    }
    private static String resolveProperties(String value, Map<String,String> properties) {
        if (value.length() > MAX_EXPANDED_VERSION_LENGTH) return "<version exceeds inspection limit>";
        String result = value;
        Pattern ref = Pattern.compile("\\$\\{([^}]+)}");
        for (int i = 0; i < 10; i++) {
            Matcher matcher = ref.matcher(result); StringBuffer buffer = new StringBuffer(); boolean replaced = false;
            while (matcher.find()) {
                String replacement = properties.get(matcher.group(1));
                if (replacement == null) replacement = matcher.group(); else replaced = true;
                matcher.appendReplacement(buffer, Matcher.quoteReplacement(replacement));
                if (buffer.length() > MAX_EXPANDED_VERSION_LENGTH) return value;
            }
            matcher.appendTail(buffer); result = buffer.toString();
            if (result.length() > MAX_EXPANDED_VERSION_LENGTH) return value;
            if (!replaced) break;
        }
        return result;
    }
    private static Document parseXml(String xml) {
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            f.setXIncludeAware(false); f.setExpandEntityReferences(false); f.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, ""); f.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            var builder = f.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler() {
                @Override public void error(org.xml.sax.SAXParseException e) throws SAXException { throw e; }
                @Override public void fatalError(org.xml.sax.SAXParseException e) throws SAXException { throw e; }
            });
            return builder.parse(new InputSource(new StringReader(xml)));
        } catch (Exception ex) { return null; }
    }
    private static String firstText(Document doc, String... names) {
        for (String name : names) { NodeList n = doc.getElementsByTagName(name); if (n.getLength() > 0) return n.item(0).getTextContent().trim(); }
        return null;
    }
    private static String childText(Element el, String tag) {
        NodeList n = el.getElementsByTagName(tag); return n.getLength() == 0 ? null : n.item(0).getTextContent().trim();
    }
}
