package vulntool.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Priority and gaps, through the main seam: an SBOM and recorded data in, a JSON report out. */
class RankingTest {
    private RecordedSources sources;

    @BeforeEach
    void startSources() throws Exception {
        sources = new RecordedSources();
    }

    @AfterEach
    void stopSources() {
        sources.close();
    }

    @Test
    void putsKnownExploitedFindingsFirstThenOrdersByEpss() throws Exception {
        JsonNode findings = reportFor("ranking").path("findings");

        // Tomcat's CVE has a lower EPSS than the commons-text one, but it is in KEV.
        assertThat(findings).extracting(RankingTest::cve)
                .startsWith("CVE-2025-24813", "CVE-2022-42889", "CVE-2022-1471", "CVE-2025-31650");
        assertThat(findings).extracting(f -> f.at("/priority/rank").asInt()).startsWith(1, 2, 3, 4);
        List<Double> restOfEpss = new ArrayList<>();
        findings.forEach(f -> restOfEpss.add(f.at("/priority/epss").asDouble()));
        assertThat(restOfEpss.subList(1, restOfEpss.size())).isSortedAccordingTo((a, b) -> Double.compare(b, a));
    }

    @Test
    void looksUpEveryCveWhenThereAreMoreThanEpssTakesAtOnce() throws Exception {
        JsonNode first = reportFor("many-cves").path("findings").get(0);

        // The 101st CVE, and the only one with a score.
        assertThat(first.path("id").asText()).isEqualTo("TEST-101");
        assertThat(first.at("/priority/epss").asDouble()).isEqualTo(0.99931);
    }

    @Test
    void showsWhyAFindingHasItsPriority() throws Exception {
        JsonNode findings = reportFor("ranking").path("findings");

        JsonNode tomcat = findings.get(0).path("priority");
        assertThat(tomcat.path("knownExploited").asBoolean()).isTrue();
        assertThat(tomcat.path("epss").asDouble()).isEqualTo(0.99753);
        assertThat(tomcat.path("severity").asText()).isEqualTo("CRITICAL");
        assertThat(tomcat.path("reason").asText())
                .isEqualTo("Known to be exploited (in CISA KEV since 2025-04-01); EPSS 99.8%; severity CRITICAL");
        assertThat(findings.get(1).at("/priority/reason").asText())
                .isEqualTo("Not in CISA KEV; EPSS 99.9%; severity CRITICAL");
    }

    @Test
    void ordersBySeverityWhenThereIsNoCveToLookUp() throws Exception {
        JsonNode findings = reportFor("no-cve").path("findings");

        assertThat(findings).extracting(f -> f.path("id").asText())
                .containsExactly("TEST-CRITICAL", "TEST-HIGH", "TEST-MODERATE", "TEST-LOW", "TEST-NONE");
        assertThat(findings.get(0).at("/priority/reason").asText())
                .isEqualTo("No CVE id to look up in CISA KEV or EPSS; severity CRITICAL");
        assertThat(findings.get(4).at("/priority/reason").asText())
                .isEqualTo("No CVE id to look up in CISA KEV or EPSS; severity unknown");
    }

    @Test
    void listsEveryPackageItCouldNotCheck() throws Exception {
        JsonNode report = reportFor("gaps");

        assertThat(report.path("findings")).extracting(RankingTest::cve).containsExactly("CVE-2022-42889");
        assertThat(gaps(report)).containsExactly(
                "package com.example:in-house 3.1: No package URL in the SBOM",
                "package left-pad 1.3.0: Not a Maven package",
                "package org.example:versionless: No version in the SBOM",
                "package org.example:unrecorded 1.0: OSV answered 500");
    }

    @Test
    void reportsNoGapsWhenEverythingWasChecked() throws Exception {
        JsonNode report = reportFor("ranking");

        assertThat(report.path("notChecked").isArray()).isTrue();
        assertThat(report.path("notChecked")).isEmpty();
    }

    @Test
    void stillRanksWhenKevIsUnavailable() throws Exception {
        sources.breakPath("/kev");

        JsonNode report = reportFor("ranking");

        assertThat(gaps(report)).containsExactly("source CISA KEV: CISA KEV answered 500");
        JsonNode first = report.path("findings").get(0);
        assertThat(cve(first)).isEqualTo("CVE-2022-42889");
        assertThat(first.at("/priority/knownExploited").isNull()).isTrue();
        assertThat(first.at("/priority/reason").asText())
                .isEqualTo("CISA KEV not checked; EPSS 99.9%; severity CRITICAL");
    }

    @Test
    void stillRanksWhenEpssIsUnavailable() throws Exception {
        sources.breakPath("/epss");

        JsonNode report = reportFor("ranking");

        assertThat(gaps(report)).containsExactly("source EPSS: EPSS answered 500");
        JsonNode first = report.path("findings").get(0);
        assertThat(cve(first)).isEqualTo("CVE-2025-24813");
        assertThat(first.at("/priority/epss").isNull()).isTrue();
        assertThat(first.at("/priority/reason").asText()).contains("EPSS not checked");
        assertThat(cve(report.path("findings").get(1))).isEqualTo("CVE-2022-42889");
    }

    @Test
    void listsEveryPackageWhenOsvIsUnreachable() throws Exception {
        DataSources closed = sources.sources();
        sources.close();

        JsonNode report = new ObjectMapper().readTree(new Engine(closed).analyze(sbom("mixed")));

        assertThat(report.path("findings")).isEmpty();
        assertThat(gaps(report)).contains(
                "package org.apache.commons:commons-text 1.9: Could not reach OSV",
                "package org.slf4j:slf4j-api 2.0.16: Could not reach OSV",
                "package org.yaml:snakeyaml 1.33: Could not reach OSV");
    }

    @Test
    void warnsThatVulnerabilitiesMayBeMissingWhenOsvFails() throws Exception {
        sources.breakPath("/v1/query");

        JsonNode report = reportFor("mixed");

        assertThat(report.path("findings")).isEmpty();
        assertThat(warnings(report)).containsExactly(
                "3 of 3 dependencies were not checked, so vulnerabilities may be missing: OSV answered 500");
    }

    @Test
    void warnsThatTheOrderMayBeWrongWhenAPrioritySourceFails() throws Exception {
        sources.breakPath("/kev");
        sources.breakPath("/epss");

        assertThat(warnings(reportFor("ranking"))).containsExactly(
                "EPSS was not checked, so the order of the findings may be wrong: EPSS answered 500",
                "CISA KEV was not checked, so the order of the findings may be wrong: CISA KEV answered 500");
    }

    @Test
    void doesNotWarnAboutPackagesNoLookupCouldCheck() throws Exception {
        // Three of its gaps are packages that cannot be looked up, and one is a failed lookup.
        assertThat(warnings(reportFor("gaps"))).containsExactly(
                "1 of 2 dependencies were not checked, so vulnerabilities may be missing: OSV answered 500");
        assertThat(reportFor("ranking").path("warnings").isArray()).isTrue();
        assertThat(warnings(reportFor("ranking"))).isEmpty();
    }

    private static List<String> warnings(JsonNode report) {
        return StreamSupport.stream(report.path("warnings").spliterator(), false).map(JsonNode::asText).toList();
    }

    private JsonNode reportFor(String sbom) throws Exception {
        return new ObjectMapper().readTree(new Engine(sources.sources()).analyze(sbom(sbom)));
    }

    private static Path sbom(String name) throws Exception {
        return Path.of(RankingTest.class.getResource("/sbom/" + name + ".json").toURI());
    }

    private static List<String> gaps(JsonNode report) {
        return StreamSupport.stream(report.path("notChecked").spliterator(), false)
                .map(g -> g.path("type").asText() + " " + g.path("name").asText()
                        + (g.path("version").isTextual() ? " " + g.path("version").asText() : "")
                        + ": " + g.path("reason").asText())
                .toList();
    }

    private static String cve(JsonNode finding) {
        return StreamSupport.stream(finding.path("aliases").spliterator(), false)
                .map(JsonNode::asText).filter(a -> a.startsWith("CVE-")).findFirst().orElse("");
    }
}
