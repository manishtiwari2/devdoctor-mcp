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
            else checkJavaTarget(doc, findings);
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
            Matcher port = Pattern.compile("(?m)^\\s*server\\.port\\s*:\\s*([^\\s#]+)").matcher(text);
            if (port.find() && !port.group(1).startsWith("${")) {
                try { int n = Integer.parseInt(port.group(1)); if (n < 1 || n > 65535) findings.add(issue("MEDIUM", "HIGH", "INVALID_CONFIGURED_PORT", "Configured server.port is outside the TCP port range", Map.of("file", rel, "configuredPort", n), "Set server.port to an integer from 1 to 65535.", "Restart and confirm the application binds successfully.")); }
                catch (NumberFormatException ex) { findings.add(issue("MEDIUM", "HIGH", "INVALID_CONFIGURED_PORT", "Configured server.port is not an integer", Map.of("file", rel), "Set server.port to an integer from 1 to 65535.", "Restart and confirm the application binds successfully.")); }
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
            boolean unresolvedVersion = resolvedVersion != null && isUnresolvedVersion(resolvedVersion);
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
        Element project = doc.getDocumentElement();
        for (Node node = project.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (!(node instanceof Element container) || !container.getTagName().equals("properties")) continue;
            NodeList children = container.getChildNodes();
            for (int i = 0; i < children.getLength(); i++) {
                if (children.item(i) instanceof Element element) {
                    String name = element.getTagName();
                    values.put(name, WorkspacePolicy.isSensitiveKey(name) ? "[REDACTED]" : element.getTextContent().trim());
                }
            }
            break;
        }
        return values;
    }
    private static void checkJavaTarget(Document doc, List<DiagnosticReport> findings) {
        Map<String,String> properties = readProperties(doc);
        for (String name : List.of("maven.compiler.release", "maven.compiler.source", "java.version")) {
            String target = properties.get(name);
            if (target == null) continue;
            String resolved = resolveProperties(target, properties);
            if (isUnresolvedVersion(resolved)) {
                findings.add(issue("MEDIUM", "HIGH", "UNRESOLVED_JAVA_TARGET",
                        "The Java compiler target could not be resolved from local POM properties",
                        Map.of("file", "pom.xml", "property", name),
                        "Check the target property and its references, including any inherited values.",
                        "Compare the effective Maven compiler target with the JDK used for compilation."));
            } else if (resolved.matches("\\d{1,2}")) {
                int configured = Integer.parseInt(resolved), running = Runtime.version().feature();
                if (configured > running) findings.add(issue("HIGH", "CONFIRMED", "JAVA_VERSION_MISMATCH", "Project compiler target exceeds the running JDK", Map.of("configuredJava", configured, "runtimeJava", running), "Use a JDK at least as new as the configured target, or lower the target.", "Re-run compilation using the intended JDK."));
            }
            return;
        }
    }
    private static boolean isUnresolvedVersion(String value) {
        return value.contains("${") || value.contains("[REDACTED]") || value.equals("<version exceeds inspection limit>");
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
    private static String childText(Element el, String tag) {
        NodeList n = el.getElementsByTagName(tag); return n.getLength() == 0 ? null : n.item(0).getTextContent().trim();
    }
}
