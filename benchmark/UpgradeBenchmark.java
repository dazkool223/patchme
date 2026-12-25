import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.Tree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.SourcePositions;
import com.sun.source.util.Trees;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import vulntool.engine.DataSources;
import vulntool.engine.Engine;

/**
 * Compares what the upgrade check predicts with what the compiler says. For every upgrade in the report of an
 * application in benchmark/apps, it follows the instructions of the report in a copy of the project, lets Maven or Gradle
 * choose the libraries, and compiles the source that did not change. Only compiles our own applications, and runs none.
 *
 * <p>Run it in the root of the repository, after building the CLI and the applications:
 * {@code java -Xmx3g -cp cli/target/patchme.jar benchmark/UpgradeBenchmark.java [report] [application...]}
 */
public class UpgradeBenchmark {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final JavaCompiler JAVAC = ToolProvider.getSystemJavaCompiler();
    private static final Path APPS = Path.of("benchmark/apps");
    private static final boolean IS_WINDOWS = File.separatorChar == '\\';
    /** Each starts Maven or Gradle, which need memory of their own. */
    private static final int AT_ONCE = 4;

    /** Part of a source file. The place is a method, such as bench.Api.show, or a class for what is in no method. */
    record Part(String place, long start, long end, long firstLine, long lastLine) {
    }

    /** @param broken what does not compile, with the first message of the compiler for each place */
    record Outcome(String app, String upgrade, boolean isSpringBoot, String result, Set<String> predicted,
            Map<String, String> broken) {
        List<String> correct() {
            return predicted.stream().filter(broken::containsKey).toList();
        }

        List<String> falseAlarms() {
            return predicted.stream().filter(p -> !broken.containsKey(p)).toList();
        }

        List<String> missed() {
            return broken.keySet().stream().filter(p -> !predicted.contains(p)).toList();
        }
    }

    public static void main(String[] args) throws Exception {
        Path report = Path.of(args.length > 0 ? args[0] : "benchmark/UPGRADES.md");
        List<Path> apps;
        try (Stream<Path> found = Files.list(APPS)) {
            apps = found.filter(f -> Files.isDirectory(f.resolve("src")))
                    .filter(f -> args.length < 2 || List.of(args).contains(f.getFileName().toString())).sorted().toList();
        }
        Path work = Files.createTempDirectory("upgrades");
        ExecutorService pool = Executors.newFixedThreadPool(AT_ONCE);
        List<Future<Outcome>> running = new ArrayList<>();
        try {
            for (Path app : apps) {
                String name = app.getFileName().toString();
                running.add(pool.submit(() -> compile(work, app, null)));
                System.err.println("Scanning " + name);
                JsonNode upgrades = JSON.readTree(new Engine(DataSources.PUBLIC).analyze(jarOf(app))).path("upgrades");
                for (JsonNode upgrade : upgrades) {
                    running.add(pool.submit(() -> compile(work, app, upgrade)));
                }
            }
            List<Outcome> outcomes = new ArrayList<>();
            for (Future<Outcome> outcome : running) {
                outcomes.add(outcome.get());
            }
            List<Outcome> unchanged = outcomes.stream().filter(o -> o.upgrade() == null).toList();
            if (unchanged.stream().anyMatch(o -> !o.broken().isEmpty())) {
                throw new IllegalStateException("Does not compile without an upgrade: " + unchanged);
            }
            outcomes.removeAll(unchanged);
            Files.writeString(report, markdown(outcomes));
            System.out.println(summary(outcomes));
        } finally {
            pool.shutdownNow();
            delete(work);
        }
    }

    /** @param upgrade null to compile the application as it is */
    private static Outcome compile(Path work, Path app, JsonNode upgrade) throws Exception {
        Path copy = Files.createTempDirectory(work, "app");
        copyProjects(copy);
        Path project = copy.resolve(app.getFileName());
        boolean isGradle = Files.exists(project.resolve("build.gradle"));
        if (upgrade != null) {
            change(project.resolve(isGradle ? "build.gradle" : "pom.xml"), upgrade, isGradle);
        }
        String classPath = isGradle ? gradleClassPath(project) : mavenClassPath(project);
        List<Path> sources;
        try (Stream<Path> files = Files.walk(project.resolve("src/main/java"))) {
            sources = files.filter(f -> f.toString().endsWith(".java")).toList();
        }
        List<Part> parts = parts(sources);
        Map<String, String> broken = broken(sources, classPath, parts, Files.createDirectory(copy.resolve("classes")));
        delete(copy);
        String name = app.getFileName().toString();
        if (upgrade == null) {
            return new Outcome(name, null, false, null, Set.of(), broken);
        }
        Set<String> predicted = new TreeSet<>();
        for (JsonNode change : upgrade.at("/codeCheck/breakingChanges")) {
            predicted.add(placeOf(change, parts));
        }
        String first = upgrade.path("packages").get(0).asText();
        String title = first + (upgrade.path("packages").size() > 1 ? " and " + (upgrade.path("packages").size() - 1) + " more" : "")
                + " " + upgrade.path("from").asText() + " → " + upgrade.path("to").asText();
        System.err.println("  " + name + ": " + title);
        return new Outcome(name, title, first.startsWith("org.springframework.boot:"),
                upgrade.at("/codeCheck/result").asText(), predicted, broken);
    }

    /** Does what the report says: raise a version that is there, and otherwise add what it gives. */
    private static void change(Path file, JsonNode upgrade, boolean isGradle) throws IOException {
        String from = Pattern.quote(upgrade.path("from").asText());
        String to = upgrade.path("to").asText();
        if (upgrade.path("packages").get(0).asText().startsWith("org.springframework.boot:")) {
            // A child has the version from the project around it.
            Path parent = isGradle || Files.readString(file).contains("spring-boot-starter-parent") ? file
                    : file.resolve("../../pom.xml").normalize();
            String text = Files.readString(parent);
            String changed = text.replaceFirst(isGradle ? "(org\\.springframework\\.boot' version ')" + from
                    : "(spring-boot-starter-parent</artifactId>\\s*<version>)" + from, "$1" + to);
            check(!changed.equals(text), "No Spring Boot version in " + parent);
            Files.writeString(parent, changed);
            return;
        }
        String text = Files.readString(file);
        for (JsonNode name : upgrade.path("packages")) {
            String[] parts = name.asText().split(":");
            text = isGradle ? text.replaceAll("(" + Pattern.quote(name.asText()) + ":)" + from, "$1" + to)
                    : text.replaceAll("(<artifactId>" + Pattern.quote(parts[1]) + "</artifactId>\\s*<version>)" + from, "$1" + to);
        }
        Files.writeString(file, isGradle ? text + "\n" + upgrade.path("gradle").asText() + "\n"
                : text.replaceFirst("(?m)^  <dependencies>", upgrade.path("maven").asText().replace("$", "\\$") + "\n  <dependencies>"));
    }

    private static String mavenClassPath(Path project) throws Exception {
        Path output = project.resolve("class-path.txt");
        run(project, Path.of(IS_WINDOWS ? "mvnw.cmd" : "mvnw"), "-q", "-f", project.resolve("pom.xml").toString(),
                "dependency:build-classpath", "-Dmdep.outputFile=" + output, "-Dmdep.includeScope=compile");
        return Files.readString(output).trim();
    }

    private static String gradleClassPath(Path project) throws Exception {
        Path output = project.resolve("class-path.txt");
        Path build = project.resolve("build.gradle");
        Files.writeString(build, Files.readString(build) + "\ntasks.register('writeClassPath') {\n    doLast { file('"
                + "class-path.txt').text = sourceSets.main.compileClasspath.asPath }\n}\n");
        run(project, project.resolve(IS_WINDOWS ? "gradlew.bat" : "gradlew"), "--no-daemon", "-q", "-p", project.toString(),
                "writeClassPath");
        return Files.readString(output).trim();
    }

    private static void run(Path project, Path program, String... arguments) throws Exception {
        List<String> command = new ArrayList<>(List.of(program.toAbsolutePath().toString()));
        command.addAll(List.of(arguments));
        Path log = project.resolve("log.txt");
        int code = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start().waitFor();
        check(code == 0, command + " failed:\n" + Files.readString(log));
    }

    private static Map<String, String> broken(List<Path> sources, String classPath, List<Part> parts, Path classes)
            throws IOException {
        DiagnosticCollector<JavaFileObject> messages = new DiagnosticCollector<>();
        try (StandardJavaFileManager files = JAVAC.getStandardFileManager(messages, null, null)) {
            // By default, the compiler does not look for unhandled exceptions once it has seen another error.
            JAVAC.getTask(null, files, messages, List.of("--release", "17", "-proc:none", "-parameters", "-Xmaxerrs", "10000",
                    "-XDshould-stop.ifError=FLOW", "-d", classes.toString(), "-cp", classPath), null,
                    files.getJavaFileObjectsFromPaths(sources)).call();
        }
        Map<String, String> broken = new TreeMap<>();
        for (Diagnostic<? extends JavaFileObject> message : messages.getDiagnostics()) {
            if (message.getKind() == Diagnostic.Kind.ERROR) {
                check(message.getSource() != null, "Not about the source: " + message);
                // An import that fails does no harm by itself: what uses it fails as well, or nothing does.
                placeAt(parts, message.getSource().getName(), message.getPosition()).ifPresent(place -> broken.putIfAbsent(
                        place, message.getMessage(null).lines().map(String::strip).collect(Collectors.joining(" "))));
            }
        }
        check(!broken.isEmpty() || messages.getDiagnostics().stream().noneMatch(m -> m.getKind() == Diagnostic.Kind.ERROR),
                "Only imports fail: " + messages.getDiagnostics());
        return broken;
    }

    /** With the file name in front of the place, because positions are per file. */
    private static List<Part> parts(List<Path> sources) throws IOException {
        List<Part> parts = new ArrayList<>();
        try (StandardJavaFileManager files = JAVAC.getStandardFileManager(null, null, null)) {
            JavacTask task = (JavacTask) JAVAC.getTask(null, files, null, List.of("-proc:none"), null,
                    files.getJavaFileObjectsFromPaths(sources));
            SourcePositions positions = Trees.instance(task).getSourcePositions();
            for (CompilationUnitTree file : task.parse()) {
                String before = file.getPackageName() + ".";
                for (Tree type : file.getTypeDecls()) {
                    if (type instanceof ClassTree known) {
                        add(parts, positions, file, known, before + known.getSimpleName());
                    }
                }
            }
        }
        return parts;
    }

    private static void add(List<Part> parts, SourcePositions positions, CompilationUnitTree file, ClassTree type, String name) {
        parts.add(part(positions, file, type, name));
        for (Tree member : type.getMembers()) {
            if (member instanceof MethodTree method) {
                parts.add(part(positions, file, member, name + "." + method.getName()));
            } else if (member instanceof ClassTree nested) {
                add(parts, positions, file, nested, name + "$" + nested.getSimpleName());
            }
        }
    }

    private static Part part(SourcePositions positions, CompilationUnitTree file, Tree tree, String place) {
        long start = positions.getStartPosition(file, tree);
        long end = positions.getEndPosition(file, tree);
        return new Part(fileName(file.getSourceFile().getName()) + "|" + place, start, end,
                file.getLineMap().getLineNumber(start), file.getLineMap().getLineNumber(end));
    }

    private static String fileName(String path) {
        return Path.of(path).getFileName().toString();
    }

    /** The smallest part around a position. Empty for an import. */
    private static java.util.Optional<String> placeAt(List<Part> parts, String file, long position) {
        return parts.stream().filter(p -> p.place().startsWith(fileName(file) + "|"))
                .filter(p -> p.start() <= position && position <= p.end())
                .min(java.util.Comparator.comparingLong(p -> p.end() - p.start())).map(p -> p.place().split("\\|")[1]);
    }

    /** The compiler moves the values of fields to a constructor. In the source they are in no method. */
    private static String placeOf(JsonNode change, List<Part> parts) {
        String className = change.path("class").asText();
        String method = change.path("method").asText();
        if (change.path("method").isNull() || method.equals("<clinit>")) {
            return className;
        }
        if (method.equals("<init>") && parts.stream().noneMatch(p -> p.place().endsWith("|" + className + ".<init>")
                && p.firstLine() <= change.path("line").asLong() && change.path("line").asLong() <= p.lastLine())) {
            return className;
        }
        return className + "." + method;
    }

    private static String summary(List<Outcome> outcomes) {
        StringBuilder text = new StringBuilder("""
                | Upgrades | Checked | That break something | Broken places | Predicted | Missed | False alarms |
                |---|---|---|---|---|---|---|
                """);
        text.append(row("Of single libraries", outcomes.stream().filter(o -> !o.isSpringBoot()).toList()));
        text.append(row("Of Spring Boot as a whole", outcomes.stream().filter(Outcome::isSpringBoot).toList()));
        return text.toString();
    }

    private static String row(String name, List<Outcome> outcomes) {
        return "| %s | %d | %d | %d | %d | %d | %d |\n".formatted(name, outcomes.size(),
                outcomes.stream().filter(o -> !o.broken().isEmpty()).count(),
                outcomes.stream().mapToInt(o -> o.broken().size()).sum(),
                outcomes.stream().mapToInt(o -> o.correct().size()).sum(),
                outcomes.stream().mapToInt(o -> o.missed().size()).sum(),
                outcomes.stream().mapToInt(o -> o.falseAlarms().size()).sum());
    }

    private static String markdown(List<Outcome> outcomes) {
        StringBuilder text = new StringBuilder("# Upgrade check results\n\nMade by UpgradeBenchmark.java on "
                + LocalDate.now() + ".\n\n" + summary(outcomes) + """

                A place is a method that does not compile after the upgrade, or a class for what is in no method. Missed: it
                does not compile, and the report did not say so. False alarm: the report said so, but it compiles.

                ## Per upgrade

                | Application | Upgrade | Result in the report | Broken places | Predicted | Missed | False alarms |
                |---|---|---|---|---|---|---|
                """);
        for (Outcome o : outcomes) {
            text.append("| %s | %s | %s | %d | %d | %d | %d |\n".formatted(o.app(), o.upgrade(), o.result(),
                    o.broken().size(), o.correct().size(), o.missed().size(), o.falseAlarms().size()));
        }
        text.append("\n## Every place\n\n| Application | Upgrade | Place | Prediction | What the compiler says |\n|---|---|---|---|---|\n");
        for (Outcome o : outcomes) {
            Set<String> places = new TreeSet<>(o.predicted());
            places.addAll(o.broken().keySet());
            for (String place : places) {
                text.append("| %s | %s | %s | %s | %s |\n".formatted(o.app(), o.upgrade(), place,
                        !o.broken().containsKey(place) ? "**False alarm**" : o.predicted().contains(place) ? "Correct" : "**Missed**",
                        o.broken().getOrDefault(place, "Compiles").replace("|", "\\|").replace("<", "\\<")));
            }
        }
        return text.toString();
    }

    private static Path jarOf(Path app) throws IOException {
        Path folder = app.resolve(Files.exists(app.resolve("build.gradle")) ? "build/libs" : "target");
        try (Stream<Path> files = Files.exists(folder) ? Files.list(folder) : Stream.of()) {
            return files.filter(f -> f.toString().endsWith(".jar")).findFirst()
                    .orElseThrow(() -> new IllegalStateException("Build " + app + " first"));
        }
    }

    /** All of them, because they share a project file. Without what was built. */
    private static void copyProjects(Path to) throws IOException {
        try (Stream<Path> files = Files.walk(APPS)) {
            for (Path file : files.toList()) {
                Path relative = APPS.relativize(file);
                if (Stream.of("target", "build", ".gradle").noneMatch(built -> relative.getNameCount() > 1
                        && relative.getName(1).toString().equals(built)) && Files.isRegularFile(file)) {
                    Files.createDirectories(to.resolve(relative).getParent());
                    Files.copy(file, to.resolve(relative));
                }
            }
        }
    }

    private static void delete(Path folder) throws IOException {
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path file : files.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.delete(file);
            }
        }
    }

    private static void check(boolean isRight, String otherwise) {
        if (!isRight) {
            throw new IllegalStateException(otherwise);
        }
    }
}
