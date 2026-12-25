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
                .isEqualTo("None of the 1 endpoints was seen to call it. Calls made through reflection are not followed");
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
    void doesNotKnowWhenTheVulnerableMethodIsNotKnown() throws Exception {
        Path jar = Files.write(dir.resolve("app.jar"), zip(Map.of("BOOT-INF/lib/snakeyaml-1.33.jar", zip(Map.of(
                "META-INF/maven/org.yaml/snakeyaml/pom.properties", properties("org.yaml", "snakeyaml", "1.33"))))));

        assertThat(findings(jar)).isNotEmpty().allSatisfy(finding -> {
            assertThat(finding.at("/reachability/verdict").asText()).isEqualTo("Unknown");
            assertThat(finding.at("/reachability/reason").asText()).isEqualTo("The vulnerable method is not known");
        });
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
        List<String> annotations = Stream.of("RestController", "RequestMapping", "GetMapping", "PostMapping")
                .map(name -> "package org.springframework.web.bind.annotation;\n"
                        + "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)\n"
                        + "public @interface " + name + " { String[] value() default {}; }").toList();
        Path spring = compile("spring", Path.of(""), annotations.toArray(String[]::new));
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
            JsonNode report = new ObjectMapper().readTree(new Engine(sources.sources()).analyze(file));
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
