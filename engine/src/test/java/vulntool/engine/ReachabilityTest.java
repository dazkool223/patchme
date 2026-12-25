package vulntool.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A Spring Boot JAR in, a Reachability verdict out. The applications are compiled here, against stand-ins for Spring and
 * for commons-text 1.9, whose vulnerable method is known.
 */
class ReachabilityTest {
    private static final String CONTROLLER = """
            package app;
            import org.springframework.web.bind.annotation.*;
            """;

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
    void showsTheCallPathFromTheEndpointToTheVulnerableMethod() throws Exception {
        JsonNode reachability = scan(CONTROLLER + """
                @RestController @RequestMapping("/pages")
                class Pages {
                    private final Renderer renderer;
                    Pages(Renderer renderer) { this.renderer = renderer; }
                    @GetMapping("/health") String health() { return "ok"; }
                    @PostMapping("/render") String render(String text) { return renderer.render(text); }
                }
                class Renderer {
                    String render(String text) {
                        return org.apache.commons.text.StringSubstitutor.createInterpolator().replace(text);
                    }
                }
                """);

        assertThat(reachability.path("verdict").asText()).isEqualTo("Reachable");
        assertThat(reachability.path("endpoint").asText()).isEqualTo("POST /pages/render");
        assertThat(texts(reachability.path("callPath"))).containsExactly(
                "app.Pages.render",
                "app.Renderer.render",
                "org.apache.commons.text.StringSubstitutor.createInterpolator",
                "org.apache.commons.text.lookup.StringLookupFactory.interpolatorStringLookup");
    }

    @Test
    void findsNoPathWhenOnlyUnusedCodeCallsTheVulnerableMethod() throws Exception {
        JsonNode reachability = scan(CONTROLLER + """
                @RestController
                class Pages {
                    @GetMapping("/health") String health() { return "ok"; }
                }
                class Unused {
                    Object render() { return org.apache.commons.text.StringSubstitutor.createInterpolator(); }
                }
                """);

        assertThat(reachability.path("verdict").asText()).isEqualTo("No path found");
        assertThat(reachability.path("callPath")).isEmpty();
        assertThat(reachability.path("reason").asText())
                .isEqualTo("None of the 1 endpoints was seen to call it. "
                        + "Calls that libraries make through reflection are not followed");
    }

    /** One call graph for both would join the object that /create makes to the call that /run makes. */
    @Test
    void doesNotBlameAnEndpointForWhatAnotherOneCreates() throws Exception {
        JsonNode reachability = scan(CONTROLLER + """
                @RestController
                class Pages {
                    @GetMapping("/create") Object create() { return new org.apache.commons.text.Interpolating(); }
                    @GetMapping("/run") Object run(org.apache.commons.text.Task task) { return task.run(); }
                }
                """);

        assertThat(reachability.path("verdict").asText()).isEqualTo("No path found");
    }

    @Test
    void doesNotKnowWhenTheApplicationCallsItWhileStarting() throws Exception {
        JsonNode reachability = scan(CONTROLLER + """
                @RestController
                class Pages {
                    private final org.apache.commons.text.StringSubstitutor text =
                            org.apache.commons.text.StringSubstitutor.createInterpolator();
                    @GetMapping("/render") String render(String input) { return text.replace(input); }
                }
                """);

        assertThat(reachability.path("verdict").asText()).isEqualTo("Unknown");
        assertThat(reachability.path("reason").asText())
                .isEqualTo("Called while the application starts, by app.Pages.<init>, so endpoints may use the result");
    }

    @Test
    void doesNotKnowWhenALibraryCannotBeRead() throws Exception {
        byte[] library = zip(Map.of("a", new byte[100]));

        JsonNode reachability = scan(CONTROLLER + """
                @RestController
                class Pages {
                    @GetMapping("/health") String health() { return "ok"; }
                }
                """, Map.of("BOOT-INF/lib/damaged.jar", Arrays.copyOf(library, library.length / 2)));

        assertThat(reachability.path("verdict").asText()).isEqualTo("Unknown");
        assertThat(reachability.path("reason").asText()).isEqualTo("damaged.jar could not be read");
    }

    @Test
    void doesNotKnowWithoutEndpoints() throws Exception {
        JsonNode reachability = scan("package app; class Job { }");

        assertThat(reachability.path("verdict").asText()).isEqualTo("Unknown");
        assertThat(reachability.path("reason").asText()).isEqualTo("No Spring endpoints were found in the application");
    }

    @Test
    void doesNotKnowWhenOnlyAnSbomIsGiven() throws Exception {
        Path sbom = Path.of(ReachabilityTest.class.getResource("/sbom/mixed.json").toURI());

        for (JsonNode finding : findings(sbom)) {
            assertThat(finding.at("/reachability/verdict").asText()).isEqualTo("Unknown");
            assertThat(finding.at("/reachability/reason").asText()).isEqualTo("Needs the built JAR, not an SBOM");
        }
    }

    @Test
    void doesNotLookUpMethodsForAnApplicationWithoutEndpoints() throws Exception {
        JsonNode reachability = scanWithPages("package app; class Job { }", Map.of());

        assertThat(reachability.path("reason").asText()).isEqualTo("No Spring endpoints were found in the application");

        assertThat(sources.requests("/github")).isZero();
    }

    @Test
    void takesTheVulnerableMethodFromTheFixCommit() throws Exception {
        sources.publishFile("/github/example/pages/commit/abc1234.diff", FIX);

        JsonNode reachability = scanPages("pages.format(text)", Map.of());

        assertThat(reachability.path("verdict").asText()).isEqualTo("Reachable");
        assertThat(texts(reachability.path("callPath")))
                .containsExactly("app.Web.show", "org.example.pages.Pages.format");
        assertThat(texts(reachability.path("vulnerableMethods"))).containsExactly("org.example.pages.Pages.format");
        assertThat(reachability.path("methodsFrom").asText()).isEqualTo("Fix commit");
        assertThat(reachability.path("approximate").asBoolean()).isFalse();
    }

    @Test
    void doesNotTakeMethodsThatTheFixOnlyShowsAsContext() throws Exception {
        sources.publishFile("/github/example/pages/commit/abc1234.diff", FIX);
        sources.publishVersions("org.example:pages:1.0", "org.example:pages:1.5", "org.example:pages:1.6");
        publishPages("1.5", "return text;", "return 1;");
        publishPages("1.6", "return text.trim();", "return 1;");

        assertThat(scanPages("pages.count()", Map.of()).path("verdict").asText()).isEqualTo("No path found");
    }

    /** An advisory can link to only one of the commits. Then what the others changed must not count as not reached. */
    @Test
    void doesNotRuleOutAPathWhenTheFixedVersionChangedMoreThanTheCommit() throws Exception {
        sources.publishFile("/github/example/pages/commit/abc1234.diff", FIX);
        sources.publishVersions("org.example:pages:1.0", "org.example:pages:1.5", "org.example:pages:1.6");
        publishPages("1.5", "return text;", "return 1;");
        publishPages("1.6", "return text.trim();", "return 2;");

        JsonNode reachability = scanPages("pages.count()", Map.of());

        assertThat(reachability.path("verdict").asText()).isEqualTo("Unknown");
        assertThat(reachability.path("reason").asText()).isEqualTo("No endpoint was seen to call what the fix commit "
                + "changed, but GET /show reaches org.example.pages.Pages.count, which the fixed version also changed");
        assertThat(texts(reachability.path("vulnerableMethods"))).containsExactly("org.example.pages.Pages.format");
    }

    @Test
    void doesNotRuleOutAPathWhenTheVersionsCannotBeCompared() throws Exception {
        sources.publishFile("/github/example/pages/commit/abc1234.diff", FIX);

        JsonNode reachability = scanPages("pages.count()", Map.of());

        assertThat(reachability.path("verdict").asText()).isEqualTo("Unknown");
        assertThat(reachability.path("reason").asText()).isEqualTo("No endpoint was seen to call what the fix commit "
                + "changed, but the versions could not be compared to confirm that this is the whole fix");
    }

    /** Between the version in use and the fix there can be many releases, with changes that have nothing to do with it. */
    @Test
    void comparesTheFixWithTheVersionJustBeforeItIfThereIsNoFixCommit() throws Exception {
        sources.publishVersions("org.example:pages:1.0", "org.example:pages:1.5", "org.example:pages:1.6");
        publishPages("1.5", "return text;", "return 2;");
        publishPages("1.6", "return text.trim();", "return 2;");

        JsonNode format = scanPages("pages.format(text)", Map.of());
        assertThat(format.path("verdict").asText()).isEqualTo("Reachable");
        assertThat(texts(format.path("vulnerableMethods"))).containsExactly("org.example.pages.Pages.format");
        assertThat(format.path("methodsFrom").asText()).isEqualTo("Version comparison");
        assertThat(format.path("approximate").asBoolean()).isTrue();

        JsonNode count = scanPages("pages.count()", Map.of());
        assertThat(count.path("verdict").asText()).isEqualTo("No path found");
        assertThat(count.path("approximate").asBoolean()).isTrue();
    }

    @Test
    void saysWhyTheVulnerableMethodCouldNotBeLookedUp() throws Exception {
        sources.breakPath("/github");

        JsonNode reachability = scanPages("pages.format(text)", Map.of());

        assertThat(reachability.path("verdict").asText()).isEqualTo("Unknown");
        assertThat(reachability.path("reason").asText())
                .isEqualTo("The vulnerable method could not be looked up: GitHub answered 500");
    }

    /** Spring runs such libraries around the endpoints, for example to read a request. */
    @Test
    void doesNotKnowWhenSpringItselfUsesTheLibrary() throws Exception {
        sources.publishFile("/github/example/pages/commit/abc1234.diff", FIX);
        Path pages = pages("return text;", "return 1;");
        Path support = compile("support", pages, """
                package org.springframework.pages;
                public class Support {
                    Object read(String text) { return new org.example.pages.Pages().format(text); }
                }
                """);

        JsonNode reachability = scanPages("pages.count()",
                Map.of("BOOT-INF/lib/spring-pages-1.0.jar", zip(filesIn(support, ""))));

        assertThat(reachability.path("verdict").asText()).isEqualTo("Unknown");
        assertThat(reachability.path("reason").asText()).isEqualTo(
                "No endpoint was seen to call it, but Spring uses this library and may call it around the endpoints");
    }

    @Test
    void canLeaveOutTheMethodsCheckedByHand() throws Exception {
        String application = CONTROLLER + """
                @RestController
                class Pages {
                    @GetMapping("/show") Object show() {
                        return org.apache.commons.text.StringSubstitutor.createInterpolator();
                    }
                }
                """;

        assertThat(scan(application).path("methodsFrom").asText()).isEqualTo("Checked by hand");
        handChecked = false;
        assertThat(scan(application).path("reason").asText()).isEqualTo("The vulnerable method is not known");
    }

    /** What GitHub answers for a commit. The unchanged method after format is there as context. */
    private static final byte[] FIX = """
            diff --git a/README.md b/README.md
            --- a/README.md
            +++ b/README.md
            @@ -1 +1 @@
            -count()
            +count() is safe
            diff --git a/core/src/main/java/org/example/pages/Pages.java b/core/src/main/java/org/example/pages/Pages.java
            --- a/core/src/main/java/org/example/pages/Pages.java
            +++ b/core/src/main/java/org/example/pages/Pages.java
            @@ -3,7 +3,7 @@ public class Pages {
                 public String format(String text) {
            -        return text;
            +        return text.trim();
                 }

                 public int count() {
                     return 1;
            diff --git a/core/src/test/java/org/example/pages/PagesTest.java b/core/src/test/java/org/example/pages/PagesTest.java
            --- a/core/src/test/java/org/example/pages/PagesTest.java
            +++ b/core/src/test/java/org/example/pages/PagesTest.java
            @@ -9,2 +9,3 @@ void count() {
            +        assertTrue(true);
            """.getBytes(StandardCharsets.UTF_8);

    private boolean handChecked = true;

    private Path pages(String format, String count) throws IOException {
        return compile("pages" + (format + count).hashCode(), Path.of(""), """
                package org.example.pages;
                public class Pages {
                    public String format(String text) { %s }
                    public int count() { %s }
                }
                """.formatted(format, count));
    }

    private void publishPages(String version, String format, String count) throws IOException {
        sources.publishFile("/maven/org/example/pages/" + version + "/pages-" + version + ".jar",
                zip(filesIn(pages(format, count), "")));
    }

    /** Scans an application whose only endpoint runs the call, with pages 1.0. */
    private JsonNode scanPages(String call, Map<String, byte[]> more) throws Exception {
        return scanWithPages(CONTROLLER + """
                @RestController
                class Web {
                    private final org.example.pages.Pages pages = new org.example.pages.Pages();
                    @GetMapping("/show") Object show(String text) { return %s; }
                }
                """.formatted(call), more);
    }

    private JsonNode scanWithPages(String application, Map<String, byte[]> more) throws Exception {
        Path pages = pages("return text;", "return 1;");
        Map<String, byte[]> library = filesIn(pages, "");
        library.put("META-INF/maven/org.example/pages/pom.properties", properties("org.example", "pages", "1.0"));
        Path spring = springAnnotations();
        Map<String, byte[]> entries = filesIn(
                compile("web" + application.hashCode(), pages, spring, application), "BOOT-INF/classes/");
        entries.put("BOOT-INF/lib/pages-1.0.jar", zip(library));
        entries.put("BOOT-INF/lib/spring-web-6.1.1.jar", zip(filesIn(spring, "")));
        entries.putAll(more);
        return findings(Files.write(dir.resolve("app.jar"), zip(entries))).get(0).path("reachability");
    }

    private Path springAnnotations() throws IOException {
        List<String> annotations = Stream.of("RestController", "RequestMapping", "GetMapping", "PostMapping")
                .map(name -> "package org.springframework.web.bind.annotation;\n"
                        + "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)\n"
                        + "public @interface " + name + " { String[] value() default {}; }").toList();
        return compile("spring", Path.of(""), annotations.toArray(String[]::new));
    }

    private JsonNode scan(String application) throws Exception {
        return scan(application, Map.of());
    }

    private JsonNode scan(String application, Map<String, byte[]> more) throws Exception {
        Path library = compile("library", Path.of(""), """
                package org.apache.commons.text;
                public class StringSubstitutor {
                    public static StringSubstitutor createInterpolator() {
                        org.apache.commons.text.lookup.StringLookupFactory.INSTANCE.interpolatorStringLookup();
                        return new StringSubstitutor();
                    }
                    public String replace(String text) { return text; }
                }
                """, """
                package org.apache.commons.text.lookup;
                public class StringLookupFactory {
                    public static final StringLookupFactory INSTANCE = new StringLookupFactory();
                    public Object interpolatorStringLookup() { return null; }
                }
                """, """
                package org.apache.commons.text;
                public interface Task { Object run(); }
                """, """
                package org.apache.commons.text;
                public class Interpolating implements Task {
                    public Object run() { return StringSubstitutor.createInterpolator(); }
                }
                """);
        Path spring = springAnnotations();
        Path classes = compile("classes", library, spring, application);

        Map<String, byte[]> commonsText = filesIn(library, "");
        commonsText.put("META-INF/maven/org.apache.commons/commons-text/pom.properties",
                properties("org.apache.commons", "commons-text", "1.9"));
        Map<String, byte[]> entries = filesIn(classes, "BOOT-INF/classes/");
        entries.put("BOOT-INF/lib/commons-text-1.9.jar", zip(commonsText));
        entries.put("BOOT-INF/lib/spring-web-6.1.1.jar", zip(filesIn(spring, "")));
        entries.putAll(more);
        return findings(Files.write(dir.resolve("app.jar"), zip(entries))).get(0).path("reachability");
    }

    private List<JsonNode> findings(Path file) {
        try {
            JsonNode report = new ObjectMapper().readTree(new Engine(sources.sources()).analyze(file, handChecked));
            return StreamSupport.stream(report.path("findings").spliterator(), false).toList();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private Path compile(String name, Path classPath, String... code) throws IOException {
        return compile(name, classPath, Path.of(""), code);
    }

    private Path compile(String name, Path classPath, Path moreClassPath, String... code) throws IOException {
        Path to = Files.createDirectories(dir.resolve(name));
        List<Source> files = new ArrayList<>();
        for (String text : code) {
            files.add(new Source(text));
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertThat(compiler.getTask(null, null, null, List.of("--release", "17", "-proc:none", "-d", to.toString(),
                "-cp", classPath + java.io.File.pathSeparator + moreClassPath), null, files).call()).isTrue();
        return to;
    }

    private static final class Source extends javax.tools.SimpleJavaFileObject {
        private final String code;

        Source(String code) {
            super(URI.create("string:///" + code.replaceFirst("(?s).*?(class|@?interface) (\\w+).*", "$2") + ".java"), Kind.SOURCE);
            this.code = code;
        }

        @Override
        public CharSequence getCharContent(boolean ignoreEncodingErrors) {
            return code;
        }
    }

    private static Map<String, byte[]> filesIn(Path folder, String prefix) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (Stream<Path> found = Files.walk(folder)) {
            for (Path file : found.filter(Files::isRegularFile).toList()) {
                files.put(prefix + folder.relativize(file).toString().replace('\\', '/'), Files.readAllBytes(file));
            }
        }
        return files;
    }

    private static byte[] properties(String group, String artifact, String version) {
        return ("groupId=" + group + "\nartifactId=" + artifact + "\nversion=" + version + "\n")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
            }
        }
        return bytes.toByteArray();
    }

    private static List<String> texts(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false).map(JsonNode::asText).toList();
    }
}
