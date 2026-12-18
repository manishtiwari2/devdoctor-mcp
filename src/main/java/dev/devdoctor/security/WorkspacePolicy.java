package dev.devdoctor.security;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class WorkspacePolicy {
    private static final int MAX_TEXT_BYTES = 1_000_000;
    private static final String SECRET_KEY = "(?:password|passwd|pwd|secret|token|client[_-]?secret|access[_-]?token|refresh[_-]?token|authorization|api[_-]?key|private[_-]?key|credential)";
    private static final Pattern SENSITIVE_PROPERTY = Pattern.compile("(?i)(?:^|[._-])" + SECRET_KEY + "$");
    private static final Pattern QUOTED_SECRET = Pattern.compile("(?i)([\\\"']?" + SECRET_KEY + "[\\\"']?\\s*[:=]\\s*)([\\\"'])(?:\\\\[^\\r\\n]|(?!\\2)[^\\\\\\r\\n])*+(?:\\2|(?=\\r|\\n|$))");
    private static final Pattern UNQUOTED_SECRET = Pattern.compile("(?i)([\\\"']?" + SECRET_KEY + "[\\\"']?\\s*[:=]\\s*)([^\\s,;{}\\]\\\"']+)");
    private static final Pattern BEARER = Pattern.compile("(?i)(\\bBearer\\s+)([A-Za-z0-9._~+/-]+=*)");
    private static final Pattern URL_PASSWORD = Pattern.compile("(?i)(://[^:/\\s]+:)([^@/\\s]+)(@)");
    private static final Pattern PRIVATE_KEY = Pattern.compile("(?m)(-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----)[\\s\\S]*?(-----END [A-Z0-9 ]*PRIVATE KEY-----)");
    private final Path configuredRoot;
    private final Path root;

    public WorkspacePolicy() {
        this(Path.of(System.getenv().getOrDefault("DEVDOC_WORKSPACE", System.getProperty("user.dir"))));
    }
    public WorkspacePolicy(Path root) {
        configuredRoot = root.toAbsolutePath().normalize();
        try { this.root = configuredRoot.toRealPath(); }
        catch (IOException e) { throw new IllegalArgumentException("Workspace root must exist and be accessible", e); }
    }
    public Path root() { return root; }
    public Path resolve(String relative) throws IOException {
        if (relative == null || relative.isBlank()) return root;
        Path input = Path.of(relative);
        Path candidate = (input.isAbsolute() ? input : root.resolve(input)).normalize();
        if (!candidate.startsWith(root) && !candidate.startsWith(configuredRoot)) throw new SecurityException("Path is outside the authorized workspace");
        Path actual = candidate.toRealPath();
        if (!actual.startsWith(root)) throw new SecurityException("Symlink escapes the authorized workspace");
        return actual;
    }
    public String readText(Path path, int limit) throws IOException {
        return redact(readConfigurationText(path, limit));
    }
    /** Read configuration for internal parsing. Only sanitized diagnostic facts may be returned to callers. */
    public String readConfigurationText(Path path, int limit) throws IOException {
        Path actual = resolve(path.toString());
        if (!Files.isRegularFile(actual, LinkOption.NOFOLLOW_LINKS)) throw new SecurityException("Not an authorized regular file");
        int maxBytes = Math.min(limit, MAX_TEXT_BYTES);
        if (maxBytes < 0) throw new IllegalArgumentException("File size limit must be nonnegative");
        try (var input = Files.newInputStream(actual, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(maxBytes + 1);
            if (bytes.length > maxBytes) throw new IOException("File exceeds configured size limit");
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        }
    }
    public static String redact(String input) {
        if (input == null || input.isEmpty()) return input;
        String result = PRIVATE_KEY.matcher(input).replaceAll("$1[REDACTED]$2");
        result = BEARER.matcher(result).replaceAll("$1[REDACTED]");
        result = QUOTED_SECRET.matcher(result).replaceAll("$1$2[REDACTED]$2");
        result = UNQUOTED_SECRET.matcher(result).replaceAll("$1[REDACTED]");
        return URL_PASSWORD.matcher(result).replaceAll("$1[REDACTED]$3");
    }
    public static boolean isSensitiveKey(String key) {
        return SENSITIVE_PROPERTY.matcher(key).find();
    }
}
