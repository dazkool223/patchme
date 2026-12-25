package vulntool.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.StreamSupport;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** How to fix the findings, through the main seam: an artifact and recorded data in, a JSON report out. */
class UpgradeTest {
    private static final String TOMCAT = "org.apache.tomcat.embed:tomcat-embed-";

    private RecordedSources sources;

    @BeforeEach
    void startSources() throws Exception {
        sources = new RecordedSources();
        sources.publishVersions(TOMCAT + "core:10.1.62", TOMCAT + "el:10.1.62", TOMCAT + "websocket:10.1.62");
    }

    @AfterEach
    void stopSources() {
        sources.close();
    }

    @Test
    void movesLibrariesReleasedTogetherToOneVersionThatClearsTheirFindings() throws Exception {
        JsonNode report = reportFor("upgrade");
        JsonNode tomcat = report.path("upgrades").get(0);

        assertThat(texts(tomcat.path("packages")))
                .containsExactly(TOMCAT + "core", TOMCAT + "el", TOMCAT + "websocket");
        assertThat(tomcat.path("from").asText()).isEqualTo("10.1.34");
        assertThat(tomcat.path("to").asText()).isEqualTo("10.1.62");
        assertThat(tomcat.path("stillAffectedBy")).isEmpty();
        assertThat(tomcat.path("stillAffectedBy").isArray()).isTrue();
        List<Integer> tomcatRanks = StreamSupport.stream(report.path("findings").spliterator(), false)
                .filter(f -> f.path("package").asText().startsWith(TOMCAT))
                .map(f -> f.at("/priority/rank").asInt()).toList();
        assertThat(tomcat.path("fixes")).extracting(JsonNode::asInt).containsExactlyElementsOf(tomcatRanks);
    }

    @Test
    void pointsEachFindingToItsUpgrade() throws Exception {
        JsonNode report = reportFor("upgrade");

        for (JsonNode finding : report.path("findings")) {
            JsonNode upgrade = report.path("upgrades").get(finding.path("upgrade").asInt() - 1);
            assertThat(texts(upgrade.path("packages"))).contains(finding.path("package").asText());
        }
    }

    @Test
    void showsHowToForceALibraryThatIsNotDeclaredInMaven() throws Exception {
        JsonNode tomcat = reportFor("upgrade").path("upgrades").get(0);

        assertThat(tomcat.path("declared").asBoolean(true)).isFalse();
        assertThat(tomcat.path("how").asText()).startsWith("You do not declare this yourself. Add this to pom.xml");
        assertThat(tomcat.path("maven").asText()).isEqualTo("""
                <dependencyManagement>
                  <dependencies>
                    <dependency>
                      <groupId>org.apache.tomcat.embed</groupId>
                      <artifactId>tomcat-embed-core</artifactId>
                      <version>10.1.62</version>
                    </dependency>
                    <dependency>
                      <groupId>org.apache.tomcat.embed</groupId>
                      <artifactId>tomcat-embed-el</artifactId>
                      <version>10.1.62</version>
                    </dependency>
                    <dependency>
                      <groupId>org.apache.tomcat.embed</groupId>
                      <artifactId>tomcat-embed-websocket</artifactId>
                      <version>10.1.62</version>
                    </dependency>
                  </dependencies>
                </dependencyManagement>""");
        assertThat(tomcat.has("gradle")).isFalse();
    }

    @Test
    void saysWhereToChangeALibraryThatIsDeclared() throws Exception {
        JsonNode text = reportFor("upgrade").path("upgrades").get(1);

        assertThat(texts(text.path("packages"))).containsExactly("org.apache.commons:commons-text");
        assertThat(text.path("to").asText()).isEqualTo("1.10.0");
        assertThat(text.path("declared").asBoolean()).isTrue();
        assertThat(text.path("how").asText()).startsWith("You declare this yourself. If pom.xml gives it a version");
    }

    @Test
    void skipsAFixedVersionThatWasNeverPublished() throws Exception {
        sources.close();
        sources = new RecordedSources();
        for (String library : List.of("core", "el", "websocket")) {
            sources.publishVersions(TOMCAT + library + ":10.1.34", TOMCAT + library + ":10.1.63",
                    TOMCAT + library + ":10.1.64", TOMCAT + library + ":10.1.63-RC1", TOMCAT + library + ":11.0.0");
        }

        JsonNode tomcat = reportFor("upgrade").path("upgrades").get(0);

        assertThat(tomcat.path("to").asText()).isEqualTo("10.1.63");
        assertThat(tomcat.path("packages")).hasSize(3);
        assertThat(tomcat.path("published").asBoolean()).isTrue();
    }

    @Test
    void goesOnWhenTheFixedVersionHasProblemsOfItsOwn() throws Exception {
        sources.publishVersions("org.example:chain:1.1", "org.example:chain:1.2", "org.example:chain:2.0");

        JsonNode upgrades = reportFor("chain").path("upgrades");

        assertThat(upgrades).hasSize(1);
        assertThat(upgrades.get(0).path("to").asText()).isEqualTo("1.2");
        assertThat(texts(upgrades.get(0).path("stillAffectedBy"))).containsExactly("TEST-NEXT-MAJOR");
    }

    @Test
    void leavesOutALibraryThatHasNoSuchVersion() throws Exception {
        sources.close();
        sources = new RecordedSources();
        sources.publishVersions(TOMCAT + "core:10.1.62", TOMCAT + "websocket:10.1.62");

        JsonNode tomcat = reportFor("upgrade").path("upgrades").get(0);

        assertThat(texts(tomcat.path("packages"))).containsExactly(TOMCAT + "core", TOMCAT + "websocket");
    }

    @Test
    void onlySuggestsWhatTheAdvisorySaysWhenVersionsCannotBeChecked() throws Exception {
        sources.breakPath("/deps");

        JsonNode tomcat = reportFor("upgrade").path("upgrades").get(0);

        assertThat(texts(tomcat.path("packages"))).containsExactly(TOMCAT + "core");
        assertThat(tomcat.path("to").asText()).isEqualTo("10.1.62");
        assertThat(tomcat.path("published").isNull()).isTrue();
    }

    @Test
    void saysWhenItCouldNotCheckTheNewVersion() throws Exception {
        // There is no recording for snakeyaml 2.0, so OSV answers with an error.
        JsonNode yaml = reportFor("mixed").path("upgrades").get(1);

        assertThat(yaml.path("to").asText()).isEqualTo("2.0");
        assertThat(yaml.path("stillAffectedBy").isNull()).isTrue();
    }

    @Test
    void keepsAMoveToANewMajorVersionSeparate() throws Exception {
        JsonNode upgrades = reportFor("two-lines").path("upgrades");

        assertThat(upgrades).extracting(u -> u.path("to").asText()).containsExactly("1.5", "2.0");
        assertThat(upgrades).extracting(u -> u.path("newMajorVersion").asBoolean()).containsExactly(false, true);
        assertThat(texts(upgrades.get(0).path("stillAffectedBy"))).containsExactly("TEST-B");
        assertThat(upgrades.get(0).path("fixes")).extracting(JsonNode::asInt).containsExactly(1);
        assertThat(upgrades.get(1).path("fixes")).extracting(JsonNode::asInt).containsExactly(1, 2);
    }

    @Test
    void putsNewMajorVersionsLast() throws Exception {
        JsonNode report = reportFor("major-first");
        JsonNode upgrades = report.path("upgrades");

        assertThat(report.path("findings").get(0).path("fixedVersion").asText()).isEqualTo("2.0");
        assertThat(upgrades).extracting(u -> u.path("to").asText()).containsExactly("1.5", "2.0");
        assertThat(upgrades.get(1).path("how").asText())
                .endsWith("This is a new major version, which can need changes to your code.");
    }

    @Test
    void raisesSpringBootAsAWhole() throws Exception {
        JsonNode boot = reportFor("spring-boot").path("upgrades").get(0);

        assertThat(boot.path("how").asText()).startsWith("Raise the Spring Boot version of the project to 3.");
        assertThat(boot.has("maven")).isFalse();
    }

    /** Overriding one library under an old Spring Boot can stop the application from starting. */
    @Test
    void putsSpringBootBeforeTheLibrariesItManages() throws Exception {
        JsonNode report = reportFor("spring-boot-app");
        JsonNode upgrades = report.path("upgrades");

        assertThat(report.path("findings").get(0).path("package").asText()).isEqualTo(TOMCAT + "core");
        assertThat(texts(upgrades.get(0).path("packages"))).containsExactly("org.springframework.boot:spring-boot");
        assertThat(upgrades.get(0).path("after").isNull()).isTrue();
        assertThat(texts(upgrades.get(1).path("packages"))).containsExactly(TOMCAT + "core");
        assertThat(upgrades.get(1).path("after").asInt()).isEqualTo(1);
        assertThat(upgrades.get(1).path("how").asText())
                .startsWith("Do upgrade 1 (Spring Boot) first and scan again, because it may already fix this.");
        assertThat(report.path("findings").get(0).path("upgrade").asInt()).isEqualTo(2);
    }

    @Test
    void warnsAboutMoreThanAPatchRelease() throws Exception {
        String warning = "This is more than a patch release, so test the application afterwards.";
        JsonNode upgrades = reportFor("upgrade").path("upgrades");

        assertThat(upgrades.get(0).path("to").asText()).isEqualTo("10.1.62");
        assertThat(upgrades.get(0).path("how").asText()).doesNotContain(warning);
        assertThat(upgrades.get(1).path("to").asText()).isEqualTo("1.10.0");
        assertThat(upgrades.get(1).path("how").asText()).endsWith(warning);
    }

    @Test
    void saysInWordsWhenTheVersionCouldNotBeChecked() throws Exception {
        String warning = "It could not be checked that version 10.1.62 was published.";
        assertThat(reportFor("upgrade").path("upgrades").get(0).path("how").asText()).doesNotContain(warning);

        sources.breakPath("/deps");

        assertThat(reportFor("upgrade").path("upgrades").get(0).path("how").asText()).contains(warning);
    }

    @Test
    void suggestsNothingWithoutAFixedVersion() throws Exception {
        JsonNode report = reportFor("no-fix");

        assertThat(report.path("upgrades").isArray()).isTrue();
        assertThat(report.path("upgrades")).isEmpty();
        assertThat(report.path("findings").get(0).path("upgrade").isNull()).isTrue();
    }

    /** An implementation line, because Spring's dependency-management plugin silently ignores a constraint. */
    @Test
    void showsHowToForceALibraryThatIsNotDeclaredInGradle() throws Exception {
        JsonNode tomcat = reportFor("upgrade-gradle").path("upgrades").get(0);

        assertThat(tomcat.path("how").asText())
                .startsWith("You do not declare this yourself. Add this to build.gradle").doesNotContain("pom.xml");
        assertThat(tomcat.path("gradle").asText()).isEqualTo("""
                dependencies {
                    implementation("org.apache.tomcat.embed:tomcat-embed-core:10.1.62")
                    implementation("org.apache.tomcat.embed:tomcat-embed-el:10.1.62")
                    implementation("org.apache.tomcat.embed:tomcat-embed-websocket:10.1.62")
                }""");
        assertThat(tomcat.has("maven")).isFalse();
    }

    @Test
    void showsBothWhenTheBuildToolIsNotKnown() throws Exception {
        JsonNode tomcat = reportFor("upgrade-unknown-tool").path("upgrades").get(0);

        assertThat(tomcat.path("how").asText()).contains("pom.xml (Maven) or build.gradle (Gradle)");
        assertThat(tomcat.has("maven")).isTrue();
        assertThat(tomcat.has("gradle")).isTrue();
    }

    @Test
    void raisesSpringBootThroughItsGradlePlugin() throws Exception {
        JsonNode boot = reportFor("spring-boot-gradle").path("upgrades").get(0);

        assertThat(boot.path("how").asText()).contains("the org.springframework.boot plugin").doesNotContain("Maven");
        assertThat(boot.has("gradle")).isFalse();
    }

    @Test
    void recognisesASpringBootJarBuiltWithGradle(@TempDir Path dir) throws Exception {
        Path jar = dir.resolve("app.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            put(zip, "META-INF/MANIFEST.MF",
                    "Manifest-Version: 1.0\nSpring-Boot-Version: 3.4.1\n".getBytes(StandardCharsets.UTF_8));
            put(zip, "BOOT-INF/lib/commons-text-1.9.jar", library("org.apache.commons", "commons-text", "1.9"));
        }

        JsonNode text = new ObjectMapper().readTree(new Engine(sources.sources()).analyze(jar)).at("/upgrades/0");

        assertThat(text.has("gradle")).isTrue();
        assertThat(text.has("maven")).isFalse();
    }

    /** Gradle can also bundle libraries into one JAR, with the Maven files of each of them. */
    @Test
    void doesNotTakeBundledLibrariesForAMavenBuild(@TempDir Path dir) throws Exception {
        Path jar = dir.resolve("app.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (String name : List.of("one", "two")) {
                put(zip, "META-INF/maven/org.example/" + name + "/pom.xml",
                        "<project/>".getBytes(StandardCharsets.UTF_8));
            }
            put(zip, "BOOT-INF/lib/commons-text-1.9.jar", library("org.apache.commons", "commons-text", "1.9"));
        }

        JsonNode text = new ObjectMapper().readTree(new Engine(sources.sources()).analyze(jar)).at("/upgrades/0");

        assertThat(text.has("gradle")).isTrue();
        assertThat(text.has("maven")).isTrue();
    }

    @Test
    void readsWhatIsDeclaredFromThePomInAMavenJar(@TempDir Path dir) throws Exception {
        String pom = """
                <project xmlns="http://maven.apache.org/POM/4.0.0">
                  <dependencyManagement><dependencies><dependency>
                    <groupId>org.yaml</groupId><artifactId>snakeyaml</artifactId>
                  </dependency></dependencies></dependencyManagement>
                  <dependencies><dependency>
                    <groupId>org.apache.commons</groupId><artifactId>commons-text</artifactId>
                  </dependency></dependencies>
                </project>""";
        Path jar = dir.resolve("app.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            put(zip, "META-INF/maven/com.example/app/pom.xml", pom.getBytes(StandardCharsets.UTF_8));
            put(zip, "BOOT-INF/lib/commons-text-1.9.jar", library("org.apache.commons", "commons-text", "1.9"));
            put(zip, "BOOT-INF/lib/snakeyaml-1.33.jar", library("org.yaml", "snakeyaml", "1.33"));
        }

        JsonNode upgrades = new ObjectMapper().readTree(new Engine(sources.sources()).analyze(jar)).path("upgrades");

        assertThat(upgrades).extracting(u -> u.path("declared").asBoolean()).containsExactly(true, false);
        assertThat(upgrades).allMatch(u -> u.has("maven"));
    }

    /** Guava has two of each version, such as 32.0.0-jre and 32.0.0-android, and an advisory can name the other one. */
    @Test
    void keepsTheVariantInUse(@TempDir Path dir) throws Exception {
        String variants = "org.example:variants:";
        sources.publishVersions(variants + "1.4-jre", variants + "1.5-rc1-jre", variants + "1.5-android",
                variants + "1.5-jre", variants + "1.6-android", variants + "1.6-jre");

        assertThat(upgradesOfVariants("1.0-jre", dir)).containsExactly("1.5-jre");
        assertThat(upgradesOfVariants("1.0-android", dir)).containsExactly("1.5-android");
        assertThat(upgradesOfVariants("1.0", dir)).as("from before there were variants").containsExactly("1.5-jre");
    }

    @Test
    void doesNotSuggestAnotherVariant(@TempDir Path dir) throws Exception {
        sources.publishVersions("org.example:variants:1.5-android");
        assertThat(upgradesOfVariants("1.0-jre", dir)).isEmpty();

        sources.breakPath("/deps");
        assertThat(upgradesOfVariants("1.0-jre", dir)).isEmpty();
        assertThat(upgradesOfVariants("1.0-android", dir)).containsExactly("1.5-android");
    }

    private List<String> upgradesOfVariants(String version, Path dir) throws Exception {
        Path sbom = Files.writeString(dir.resolve("sbom.json"), """
                {"bomFormat":"CycloneDX","specVersion":"1.6","components":[
                  {"type":"library","name":"variants","purl":"pkg:maven/org.example/variants@%s"}]}
                """.formatted(version));
        JsonNode report = new ObjectMapper().readTree(new Engine(sources.sources()).analyze(sbom));
        assertThat(report.path("findings")).hasSize(1);
        return StreamSupport.stream(report.path("upgrades").spliterator(), false).map(u -> u.path("to").asText()).toList();
    }

    private JsonNode reportFor(String sbom) throws Exception {
        Path file = Path.of(UpgradeTest.class.getResource("/sbom/" + sbom + ".json").toURI());
        return new ObjectMapper().readTree(new Engine(sources.sources()).analyze(file));
    }

    private static byte[] library(String group, String artifact, String version) throws Exception {
        var bytes = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            put(zip, "META-INF/maven/" + group + "/" + artifact + "/pom.properties",
                    ("groupId=" + group + "\nartifactId=" + artifact + "\nversion=" + version)
                            .getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }

    private static void put(ZipOutputStream zip, String name, byte[] content) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content);
    }

    private static List<String> texts(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false).map(JsonNode::asText).toList();
    }
}
