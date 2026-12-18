package dev.devdoctor.security;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;
class WorkspacePolicyTest {
 @TempDir Path temp;
 @TempDir Path outside;
 @Test void blocksTraversalAndRedactsSecrets() throws Exception {var p=new WorkspacePolicy(temp);assertThrows(SecurityException.class,()->p.resolve("../escape"));assertEquals("token=[REDACTED]",WorkspacePolicy.redact("token=abc123"));}
 @Test void blocksSymlinkEscape() throws Exception {
   Path file = Files.writeString(outside.resolve("outside.txt"), "outside data");
   Path link = temp.resolve("link");
   try { Files.createSymbolicLink(link, file); }
   catch (UnsupportedOperationException | java.io.IOException | SecurityException unavailable) {
     org.junit.jupiter.api.Assumptions.abort("Symbolic links unavailable for this OS/user");
   }
   var policy = new WorkspacePolicy(temp);
   assertThrows(SecurityException.class, () -> policy.resolve("link"));
   assertThrows(SecurityException.class, () -> policy.readText(link, 100));
 }
 @Test void blocksFilesBeneathAnEscapingDirectorySymlink() throws Exception {
   Files.writeString(outside.resolve("config.properties"), "server.port=99999");
   Path link = temp.resolve("resources");
   try { Files.createSymbolicLink(link, outside); }
   catch (UnsupportedOperationException | java.io.IOException | SecurityException unavailable) {
     org.junit.jupiter.api.Assumptions.abort("Symbolic links unavailable for this OS/user");
   }
   var policy = new WorkspacePolicy(temp);
   assertThrows(SecurityException.class, () -> policy.readConfigurationText(link.resolve("config.properties"), 100));
 }
 @Test void permitsAnAuthorizedRootAccessedThroughItsConfiguredAlias() throws Exception {
   Path alias = temp.resolve("alias");
   Path file = Files.writeString(outside.resolve("config.properties"), "server.port=8080");
   try { Files.createSymbolicLink(alias, outside); }
   catch (UnsupportedOperationException | java.io.IOException | SecurityException unavailable) {
     org.junit.jupiter.api.Assumptions.abort("Symbolic links unavailable for this OS/user");
   }
   var policy = new WorkspacePolicy(alias);
   assertEquals(file.toRealPath(), policy.resolve(alias.resolve("config.properties").toString()));
   assertEquals("server.port=8080", policy.readText(alias.resolve("config.properties"), 100));
 }
 @Test void readsInWorkspaceTextAndRejectsOversizeFiles() throws Exception {
   Path file=temp.resolve("ok.txt");Files.writeString(file,"api_key=secret123");var p=new WorkspacePolicy(temp);
   assertEquals("api_key=[REDACTED]",p.readText(p.resolve("ok.txt"),100));
   assertThrows(java.io.IOException.class,()->p.readText(file,2));
 }
 @Test void rejectsNonRegularFiles() throws Exception {var p=new WorkspacePolicy(temp);assertThrows(SecurityException.class,()->p.readText(temp,100));}
 @Test void exposesOnlyCanonicalConfiguredRoot() throws Exception {var p=new WorkspacePolicy(temp);assertEquals(temp.toRealPath(),p.root());}
 @Test void redactsQuotedConfigBearerUrlAndPrivateKeySecrets() {
   String raw="""
       {"password": "json-pass", "api_key": "key-value"}
       secret: yaml-pass
       Authorization: Bearer abc.def.ghi
       url=https://user:url-pass@example.test/path
       -----BEGIN PRIVATE KEY-----
       private-material
       -----END PRIVATE KEY-----
       """;
   String redacted=WorkspacePolicy.redact(raw);
   for(String secret:java.util.List.of("json-pass","key-value","yaml-pass","abc.def.ghi","url-pass","private-material")) assertFalse(redacted.contains(secret),secret);
   assertTrue(redacted.contains("[REDACTED]"));
 }
 @Test void redactsEscapedQuotesAndIncompleteQuotedValues() {
   String raw = "password=\"fake\\\"sensitive-tail\"\nsecret='unfinished-sensitive\n";
   String redacted = WorkspacePolicy.redact(raw);
   assertFalse(redacted.contains("sensitive-tail"));
   assertFalse(redacted.contains("unfinished-sensitive"));
   assertTrue(redacted.contains("[REDACTED]"));
 }
}
