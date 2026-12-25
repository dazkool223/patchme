package vulntool.engine;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

/** Compiles a small Spring Boot JAR with stand-ins for Spring and for commons-text 1.9, whose vulnerable method is known. */
final class TestJar {
    private final Path dir;
    private final List<Path> compiled = new ArrayList<>();
    private final Map<String, byte[]> entries = new LinkedHashMap<>();

    TestJar(Path dir) throws IOException {
        this.dir = dir;
        library("commons-text-1.9.jar", """
                package org.apache.commons.text;
                public class StringSubstitutor {
                    public static StringSubstitutor createInterpolator() {
                        org.apache.commons.text.lookup.StringLookupFactory.INSTANCE.interpolatorStringLookup();
                        return new StringSubstitutor();
                    }
                }
                """, """
                package org.apache.commons.text.lookup;
                public class StringLookupFactory {
                    public static final StringLookupFactory INSTANCE = new StringLookupFactory();
                    public Object interpolatorStringLookup() { return null; }
                }
                """);
        List<String> spring = new ArrayList<>();
        for (String name : List.of("RestController", "RequestMapping", "GetMapping")) {
            spring.add(annotation("web.bind.annotation", name));
        }
        for (String name : List.of("Bean", "Configuration", "Profile")) {
            spring.add(annotation("context.annotation", name));
        }
        for (String name : List.of("Component", "Service")) {
            spring.add(annotation("stereotype", name));
        }
        spring.add("package org.springframework.web.servlet; public interface HandlerInterceptor { Object preHandle(); }");
        String function = "package org.springframework.web.servlet.function; public interface ";
        spring.add(function + "RouterFunction { }");
        spring.add(function + "HandlerFunction { Object handle(Object request); }");
        spring.add(function + "RouterFunctions { static Builder route() { return null; }\n"
                + "interface Builder { Builder GET(String path, HandlerFunction handler); RouterFunction build(); } }");
        library("spring-web-6.1.1.jar", spring.toArray(String[]::new));
    }

    private static String annotation(String where, String name) {
        return "package org.springframework." + where + ";\n"
                + "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)\n"
                + "public @interface " + name + " { String[] value() default {}; }";
    }

    /** Can use the libraries before it. */
    void library(String fileName, String... code) throws IOException {
        Map<String, byte[]> files = filesIn(compile(fileName, code), "");
        if (fileName.startsWith("commons-text")) {
            files.put("META-INF/maven/org.apache.commons/commons-text/pom.properties",
                    "groupId=org.apache.commons\nartifactId=commons-text\nversion=1.9\n".getBytes(StandardCharsets.UTF_8));
        }
        String[] parts = fileName.replace(".jar", "").split("-(?=\\d)");
        String group = Map.of("pages", "org.example", "spring-boot", "org.springframework.boot").get(parts[0]);
        if (group != null) {
            files.put("META-INF/maven/" + group + "/" + parts[0] + "/pom.properties", ("groupId=" + group + "\nartifactId="
                    + parts[0] + "\nversion=" + parts[1] + "\n").getBytes(StandardCharsets.UTF_8));
        }
        entries.put("BOOT-INF/lib/" + fileName, zip(files));
    }

    /** A library that is not in the JAR, such as a newer version of one that is. */
    byte[] otherLibrary(String... code) throws IOException {
        Path folder = compile("other", code);
        compiled.remove(folder);
        return zip(filesIn(folder, ""));
    }

    /** Adds the real library that the class is from. */
    void libraryOf(Class<?> type) throws Exception {
        Path jar = Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
        compiled.add(jar);
        entries.put("BOOT-INF/lib/" + jar.getFileName(), Files.readAllBytes(jar));
    }

    Path build(String application) throws IOException {
        entries.putAll(filesIn(compile("application", application), "BOOT-INF/classes/"));
        return Files.write(dir.resolve("app.jar"), zip(entries));
    }

    private Path compile(String name, String... code) throws IOException {
        Path to = Files.createDirectories(dir.resolve("compiled").resolve(name));
        List<Source> files = Stream.of(code).map(Source::new).toList();
        String classPath = compiled.stream().map(Path::toString).collect(Collectors.joining(File.pathSeparator));
        if (!ToolProvider.getSystemJavaCompiler().getTask(null, null, null, List.of("--release", "17", "-proc:none", "-d",
                to.toString(), "-cp", classPath), null, files).call()) {
            throw new IllegalArgumentException(name + " does not compile");
        }
        compiled.add(to);
        return to;
    }

    private static final class Source extends SimpleJavaFileObject {
        private final String code;

        Source(String code) {
            super(URI.create("string:///"
                    + code.replaceFirst("(?s).*?\\b(?:class|@?interface) (\\w+).*", "$1") + ".java"), Kind.SOURCE);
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
}
