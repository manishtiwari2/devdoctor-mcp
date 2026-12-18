package dev.devdoctor.log;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class LogAnalyzerTest {
 @Test void identifiesKnownErrorsButNotOrdinaryText(){var a=new LogAnalyzer();assertEquals("MISSING_DEPENDENCY",a.analyze("java.lang.ClassNotFoundException: org.example.Missing").getFirst().ruleId());assertTrue(a.analyze("application started").isEmpty());}
 @Test void rejectsOversizedInput(){assertThrows(IllegalArgumentException.class,()->new LogAnalyzer().analyze("x".repeat(1_000_001)));}
 @Test void identifiesPortAndMemoryErrors(){var a=new LogAnalyzer();assertEquals(1,a.analyze("java.net.BindException: Address already in use").size());assertEquals("MEMORY_EXHAUSTION",a.analyze("java.lang.OutOfMemoryError: Java heap space").getFirst().ruleId());}
 @Test void retainsDeepestCauseAsEvidenceAndNeverConfirmsFromLogAlone(){var a=new LogAnalyzer();var reports=a.analyze("org.springframework.beans.factory.BeanCreationException: outer\nCaused by: java.lang.IllegalStateException: password=hunter2");var bean=reports.stream().filter(r->r.ruleId().equals("SPRING_BEAN_CREATION")).findFirst().orElseThrow();assertEquals("MEDIUM",bean.confidence());assertTrue(bean.evidence().get("deepestCausedByLine").toString().contains("[REDACTED]"));assertFalse(bean.evidence().toString().contains("hunter2"));}
 @Test void reportsDatabaseAndMavenSummaryAsProbableNotConfirmedCauses(){var reports=new LogAnalyzer().analyze("Communications link failure\nBUILD FAILURE");assertEquals("LOW",reports.stream().filter(r->r.ruleId().equals("DATABASE_CONNECTION")).findFirst().orElseThrow().confidence());assertEquals("LOW",reports.stream().filter(r->r.ruleId().equals("MAVEN_BUILD_FAILURE")).findFirst().orElseThrow().confidence());}
 @Test void redactsBeforeTruncatingExcerptsAndExtractingCauses() {
   String secret = "sensitive-value-".repeat(30);
   var reports = new LogAnalyzer().analyze("password=" + secret + "\nClassNotFoundException\nCaused by: failure");
   assertEquals(1, reports.size());
   assertFalse(reports.getFirst().evidence().toString().contains("sensitive-value-"));
   assertTrue(reports.getFirst().evidence().toString().contains("[REDACTED]"));
 }
 @Test void boundsLongDiagnosticEvidence() {
   var reports = new LogAnalyzer().analyze("ClassNotFoundException\nCaused by: " + "x".repeat(100_000));
   assertTrue(reports.getFirst().evidence().get("deepestCausedByLine").toString().length() <= 1000);
 }
}
