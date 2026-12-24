package vulntool.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The main seam: an SBOM and recorded advisory data in, a JSON report out. */
class SbomReportTest {
    private RecordedOsv osv;

    @BeforeEach
    void startOsv() throws Exception {
        osv = new RecordedOsv();
    }

    @AfterEach
    void stopOsv() {
        osv.close();
    }

    @Test
    void listsPackageVersionAndFixedVersionForEachFinding() throws Exception {
        JsonNode findings = findingsFor("mixed");

        assertThat(findings).hasSize(2);
        JsonNode text = findings.get(0);
        assertThat(text.path("id").asText()).isEqualTo("GHSA-599f-7c49-w659");
        assertThat(text.path("aliases")).extracting(JsonNode::asText).containsExactly("CVE-2022-42889");
        assertThat(text.path("package").asText()).isEqualTo("org.apache.commons:commons-text");
        assertThat(text.path("version").asText()).isEqualTo("1.9");
        assertThat(text.path("fixedVersion").asText()).isEqualTo("1.10.0");
        assertThat(text.path("summary").asText()).isEqualTo("Arbitrary code execution in Apache Commons Text");
        JsonNode yaml = findings.get(1);
        assertThat(yaml.path("package").asText()).isEqualTo("org.yaml:snakeyaml");
        assertThat(yaml.path("fixedVersion").asText()).isEqualTo("2.0");
    }

    @Test
    void takesTheFixFromTheReleaseLineInUse() throws Exception {
        JsonNode findings = findingsFor("several-ranges");

        // The advisory lists 2.13.0 -> 2.13.2.1 and 0 -> 2.12.6.1.
        assertThat(fixFor(findings, "CVE-2020-36518")).isEqualTo("2.13.2.1");
        // 2.4.0-rc1 -> 2.12.7.1 comes first in this one.
        assertThat(fixFor(findings, "CVE-2022-42003")).isEqualTo("2.13.4.2");
    }

    @Test
    void takesTheFixFromTheNextReleaseLineWhenTheOneInUseHasNone() throws Exception {
        // 6.1.0 -> 6.1.22 was never fixed. The advisory's fix is in 6.2.
        assertThat(fixFor(findingsFor("fixed-in-next-line"), "CVE-2025-41249")).isEqualTo("6.2.11");
    }

    @Test
    void reportsNoFixedVersionWhenTheAdvisoryHasNone() throws Exception {
        JsonNode findings = findingsFor("no-fix");

        assertThat(findings).hasSize(1);
        assertThat(findings.get(0).has("fixedVersion")).isTrue();
        assertThat(findings.get(0).get("fixedVersion").isNull()).isTrue();
    }

    @Test
    void reportsNoFindingsForACleanPackage() throws Exception {
        JsonNode report = reportFor("clean");

        assertThat(report.path("findings").isArray()).isTrue();
        assertThat(report.path("findings")).isEmpty();
    }

    @Test
    void readsNestedComponents() throws Exception {
        assertThat(findingsFor("nested")).hasSize(1);
    }

    @Test
    void reportsAPackageListedTwiceOnce() throws Exception {
        assertThat(findingsFor("duplicate")).hasSize(1);
    }

    @Test
    void readsEveryPageOfOsvResults() throws Exception {
        assertThat(findingsFor("paged")).extracting(f -> f.path("id").asText()).containsExactly("TEST-1", "TEST-2");
    }

    @Test
    void failsInsteadOfReportingCleanWhenOsvReturnsAnError() {
        assertThatThrownBy(() -> reportFor("not-recorded"))
                .isInstanceOf(AnalysisException.class)
                .hasMessageContaining("OSV")
                .hasMessageContaining("org.example:unrecorded")
                .hasMessageContaining("500");
    }

    @Test
    void failsInsteadOfReportingCleanWhenOsvIsUnreachable() {
        URI closed = osv.baseUrl();
        osv.close();

        assertThatThrownBy(() -> new Engine(closed).analyze(sbom("mixed")))
                .isInstanceOf(AnalysisException.class)
                .hasMessageContaining("Could not reach OSV");
    }

    @Test
    void rejectsJsonThatIsNotCycloneDx(@TempDir Path dir) throws Exception {
        Path file = Files.writeString(dir.resolve("package.json"), "{\"name\": \"something\"}");

        assertThatThrownBy(() -> new Engine(osv.baseUrl()).analyze(file))
                .isInstanceOf(AnalysisException.class)
                .hasMessageContaining("not a CycloneDX JSON SBOM");
    }

    @Test
    void rejectsAFileThatIsNotJson(@TempDir Path dir) throws Exception {
        Path file = Files.writeString(dir.resolve("bom.xml"), "<bom/>");

        assertThatThrownBy(() -> new Engine(osv.baseUrl()).analyze(file))
                .isInstanceOf(AnalysisException.class)
                .hasMessageContaining("not a CycloneDX JSON SBOM");
    }

    @Test
    void namesAMissingFile(@TempDir Path dir) {
        assertThatThrownBy(() -> new Engine(osv.baseUrl()).analyze(dir.resolve("gone.json")))
                .isInstanceOf(AnalysisException.class)
                .hasMessageContaining("gone.json");
    }

    private JsonNode findingsFor(String sbom) throws Exception {
        return reportFor(sbom).path("findings");
    }

    private JsonNode reportFor(String sbom) throws Exception {
        return new ObjectMapper().readTree(new Engine(osv.baseUrl()).analyze(sbom(sbom)));
    }

    private static Path sbom(String name) throws Exception {
        return Path.of(SbomReportTest.class.getResource("/sbom/" + name + ".json").toURI());
    }

    private static String fixFor(JsonNode findings, String cve) {
        return StreamSupport.stream(findings.spliterator(), false)
                .filter(f -> f.path("aliases").toString().contains(cve))
                .findFirst().orElseThrow()
                .path("fixedVersion").asText();
    }
}
