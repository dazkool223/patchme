package vulntool.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A built JAR in, a JSON report out. */
class JarReportTest {
    private static final byte[] CLASS = {1, 2, 3};

    @TempDir
    private Path dir;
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
    void checksTheLibrariesInsideASpringBootJar() throws Exception {
        JsonNode report = scan(Map.of(
                "BOOT-INF/classes/App.class", CLASS,
                "META-INF/maven/com.example/app/pom.properties", properties("com.example", "app", "1.0"),
                "BOOT-INF/lib/commons-text-1.9.jar", library("org.apache.commons", "commons-text", "1.9")));

        assertThat(cves(report)).containsExactly("CVE-2022-42889");
        // The application itself is not one of its dependencies.
        assertThat(checked(report)).containsExactly("org.apache.commons:commons-text:1.9");
        assertThat(gaps(report)).isEmpty();
    }

    @Test
    void checksTheLibrariesInsideAWar() throws Exception {
        JsonNode report = scan(Map.of(
                "WEB-INF/lib/commons-text-1.9.jar", library("org.apache.commons", "commons-text", "1.9")));

        assertThat(cves(report)).containsExactly("CVE-2022-42889");
    }

    @Test
    void identifiesALibraryWithoutMavenDetailsByItsChecksum() throws Exception {
        byte[] yaml = zip(Map.of("Yaml.class", CLASS));
        sources.publish(yaml, "org.yaml:snakeyaml:1.33");

        JsonNode report = scan(Map.of("BOOT-INF/lib/snakeyaml-1.33.jar", yaml));

        assertThat(cves(report)).containsExactly("CVE-2022-1471");
    }

    @Test
    void usesTheFileNameWhenAChecksumMatchesSeveralPackages() throws Exception {
        byte[] yaml = zip(Map.of("Yaml.class", CLASS));
        sources.publish(yaml, "com.example:repackaged-yaml:1.33", "org.yaml:snakeyaml:1.33");

        assertThat(checked(scan(Map.of("BOOT-INF/lib/snakeyaml-1.33.jar", yaml))))
                .containsExactly("org.yaml:snakeyaml:1.33");
        JsonNode renamed = scan(Map.of("BOOT-INF/lib/yaml.jar", yaml));
        assertThat(checked(renamed)).isEmpty();
        assertThat(gaps(renamed)).containsExactly("yaml.jar: Its checksum matches several packages");
    }

    @Test
    void listsALibraryItCannotIdentify() throws Exception {
        JsonNode report = scan(Map.of("BOOT-INF/lib/in-house-3.jar", zip(Map.of("InHouse.class", CLASS))));

        assertThat(gaps(report)).containsExactly("in-house-3.jar: No Maven details inside, and deps.dev does not know it");
    }

    @Test
    void listsALibraryWhenTheChecksumLookupFails() throws Exception {
        sources.breakPath("/deps");

        JsonNode report = scan(Map.of("BOOT-INF/lib/snakeyaml-1.33.jar", zip(Map.of("Yaml.class", CLASS))));

        assertThat(gaps(report)).containsExactly("snakeyaml-1.33.jar: deps.dev answered 500");
        assertThat(report.at("/warnings/0").asText()).isEqualTo(
                "1 of 1 dependencies were not checked, so vulnerabilities may be missing: deps.dev answered 500");
    }

    @Test
    void doesNotMistakeABundledCopyForTheLibraryItself() throws Exception {
        byte[] slf4j = zip(Map.of(
                "META-INF/maven/org.apache.commons/commons-text/pom.properties",
                properties("org.apache.commons", "commons-text", "1.9")));
        sources.publish(slf4j, "org.slf4j:slf4j-api:2.0.16");

        JsonNode report = scan(Map.of("BOOT-INF/lib/slf4j-api-2.0.16.jar", slf4j));

        assertThat(checked(report)).containsExactly("org.slf4j:slf4j-api:2.0.16");
        assertThat(gaps(report)).containsExactly(
                "org.apache.commons:commons-text 1.9: Bundled inside slf4j-api-2.0.16.jar");
    }

    @Test
    void prefersTheSbomTheBuildPutInTheJar() throws Exception {
        String sbom = Files.readString(Path.of(JarReportTest.class.getResource("/sbom/clean.json").toURI()));

        JsonNode report = scan(Map.of(
                "META-INF/MANIFEST.MF", text("Manifest-Version: 1.0\r\nSbom-Format: CycloneDX\r\n"
                        + "Sbom-Location: META-INF/sbom/application.cdx.json\r\n\r\n"),
                "META-INF/sbom/application.cdx.json", text(sbom),
                "BOOT-INF/lib/commons-text-1.9.jar", library("org.apache.commons", "commons-text", "1.9")));

        assertThat(checked(report)).containsExactly("org.slf4j:slf4j-api:2.0.16");
    }

    @Test
    void saysAPlainJarMayHideLibraries() throws Exception {
        JsonNode report = scan(Map.of(
                "META-INF/maven/org.apache.commons/commons-text/pom.properties",
                properties("org.apache.commons", "commons-text", "1.9")));

        assertThat(cves(report)).containsExactly("CVE-2022-42889");
        assertThat(gaps(report)).containsExactly(
                "app.jar: Not a Spring Boot JAR, so only libraries that left Maven details in it were checked");
    }

    @Test
    void listsJarsKeptOutsideTheLibraryFolder() throws Exception {
        byte[] plugin = library("org.apache.commons", "commons-text", "1.9");

        assertThat(gaps(scan(Map.of("BOOT-INF/classes/plugins/feed.jar", plugin)))).containsExactly(
                "BOOT-INF/classes/plugins/feed.jar: Outside the library folder, so it was not opened");
        assertThat(gaps(scan(Map.of("lib/feed.jar", plugin)))).contains(
                "lib/feed.jar: Outside the library folder, so it was not opened");
    }

    @Test
    void listsADamagedLibrary() throws Exception {
        byte[] good = library("org.apache.commons", "commons-text", "1.9");
        byte[] damaged = java.util.Arrays.copyOf(good, good.length / 2);

        JsonNode report = scan(Map.of("BOOT-INF/lib/commons-text-1.9.jar", damaged));

        assertThat(checked(report)).isEmpty();
        assertThat(gaps(report)).containsExactly("commons-text-1.9.jar: Not a readable JAR");
    }

    @Test
    void rejectsUnsafePaths() {
        for (String path : List.of("../evil.class", "/etc/evil", "a/../../evil", "..\\evil", "C:/evil")) {
            assertThatThrownBy(() -> scan(Map.of(path, CLASS))).as(path)
                    .isInstanceOf(AnalysisException.class).hasMessageContaining("unsafe path");
        }
        assertThatThrownBy(() -> scan(Map.of("BOOT-INF/lib/a.jar", zip(Map.of("../evil", CLASS)))))
                .isInstanceOf(AnalysisException.class).hasMessageContaining("unsafe path");
    }

    @Test
    void rejectsContentOverTheLimits() throws Exception {
        byte[] bomb = zip(Map.of("zeros", new byte[5_000_000]));
        assertThat(bomb.length).isLessThan(10_000);

        assertThatThrownBy(() -> scan(Map.of("BOOT-INF/lib/a.jar", bomb), new Limits(1_000_000, 1_000_000, 100)))
                .isInstanceOf(AnalysisException.class).hasMessageContaining("unpacks to more than");
        assertThatThrownBy(() -> scan(Map.of("BOOT-INF/lib/a.jar", new byte[2000]), new Limits(1_000_000, 1000, 100)))
                .isInstanceOf(AnalysisException.class).hasMessageContaining("a.jar is larger than");
        assertThatThrownBy(() -> scan(Map.of("a", CLASS, "b", CLASS, "c", CLASS), new Limits(1_000_000, 1000, 2)))
                .isInstanceOf(AnalysisException.class).hasMessageContaining("more than 2 files");
    }

    @Test
    void rejectsAFileThatOnlyLooksLikeAJar() {
        assertThatThrownBy(() -> scan(text("PK\u0003\u0004 and then nothing useful"), Limits.DEFAULT))
                .isInstanceOf(AnalysisException.class).hasMessageContaining("not a readable JAR");
    }

    private JsonNode scan(Map<String, byte[]> entries) throws Exception {
        return scan(entries, Limits.DEFAULT);
    }

    private JsonNode scan(Map<String, byte[]> entries, Limits limits) throws Exception {
        return scan(zip(entries), limits);
    }

    private JsonNode scan(byte[] jar, Limits limits) throws Exception {
        Path file = Files.write(dir.resolve("app.jar"), jar);
        return new ObjectMapper().readTree(new Engine(sources.sources(), limits).analyze(file));
    }

    private static byte[] library(String group, String artifact, String version) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("Library.class", CLASS);
        entries.put("META-INF/maven/" + group + "/" + artifact + "/pom.properties", properties(group, artifact, version));
        return zip(entries);
    }

    private static byte[] properties(String group, String artifact, String version) {
        return text("groupId=" + group + "\nartifactId=" + artifact + "\nversion=" + version + "\n");
    }

    private static byte[] text(String content) {
        return content.getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
            }
        }
        return bytes.toByteArray();
    }

    private static List<String> cves(JsonNode report) {
        return report.path("findings").findValuesAsText("aliases").isEmpty()
                ? List.of()
                : StreamSupport.stream(report.path("findings").spliterator(), false)
                        .map(f -> f.at("/aliases/0").asText()).toList();
    }

    private static List<String> checked(JsonNode report) {
        return StreamSupport.stream(report.path("checked").spliterator(), false).map(JsonNode::asText).toList();
    }

    private static List<String> gaps(JsonNode report) {
        return StreamSupport.stream(report.path("notChecked").spliterator(), false)
                .map(g -> g.path("name").asText()
                        + (g.path("version").isTextual() ? " " + g.path("version").asText() : "")
                        + ": " + g.path("reason").asText())
                .toList();
    }
}
