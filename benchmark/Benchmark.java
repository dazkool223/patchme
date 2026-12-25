import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import vulntool.engine.DataSources;
import vulntool.engine.Engine;

/**
 * Scans the applications in benchmark/apps, whose answers are known, and writes how many verdicts are right. Each is
 * scanned with and without the methods that were checked by hand, one scan at a time. Uses the public data sources.
 *
 * <p>Run it in the root of the repository, after building the CLI and the applications:
 * {@code java -Xmx3g -cp cli/target/patchme.jar benchmark/Benchmark.java}
 */
public class Benchmark {
    private static final ObjectMapper JSON = new ObjectMapper();

    /** @param truth whether the vulnerable method can really be reached */
    record Result(String app, String cve, boolean truth, String why, String verdict, String detail, boolean isEndpointRight) {
        String mark() {
            return verdict.equals("Unknown") ? "Unknown" : verdict.equals("Reachable") == truth ? "Correct" : "Wrong";
        }
    }

    record Run(String name, List<Result> results, long seconds) {
        long count(String mark, boolean truth) {
            return results.stream().filter(r -> r.mark().equals(mark) && r.truth() == truth).count();
        }
    }

    public static void main(String[] args) throws Exception {
        Path apps = Path.of(args.length > 0 ? args[0] : "benchmark/apps");
        Path report = Path.of(args.length > 1 ? args[1] : "benchmark/RESULTS.md");
        List<Run> runs = List.of(run("Without the hand-checked list", apps, false), run("With the hand-checked list", apps, true));
        Files.writeString(report, markdown(runs));
        System.out.println(summary(runs));
    }

    private static Run run(String name, Path apps, boolean handChecked) throws IOException {
        long start = System.nanoTime();
        List<Result> results = new ArrayList<>();
        List<Path> folders;
        try (Stream<Path> found = Files.list(apps)) {
            folders = found.filter(f -> Files.exists(f.resolve("expected.json"))).sorted().toList();
        }
        for (Path app : folders) {
            System.err.println(name + ": " + app.getFileName());
            JsonNode report = JSON.readTree(new Engine(DataSources.PUBLIC).analyze(jarOf(app), handChecked));
            if (!report.path("warnings").isEmpty()) {
                throw new IllegalStateException("The scan is not complete: " + report.path("warnings"));
            }
            for (JsonNode answer : JSON.readTree(app.resolve("expected.json").toFile()).path("answers")) {
                results.add(check(app.getFileName().toString(), answer, report));
            }
        }
        return new Run(name, results, (System.nanoTime() - start) / 1_000_000_000);
    }

    private static Path jarOf(Path app) throws IOException {
        for (String folder : List.of("target", "build/libs")) {
            if (Files.isDirectory(app.resolve(folder))) {
                try (Stream<Path> files = Files.list(app.resolve(folder))) {
                    List<Path> jars = files.filter(f -> f.toString().endsWith(".jar")).toList();
                    if (jars.size() == 1) {
                        return jars.get(0);
                    }
                }
            }
        }
        throw new IllegalStateException("Build " + app + " first");
    }

    private static Result check(String app, JsonNode answer, JsonNode report) {
        String cve = answer.path("id").asText();
        for (JsonNode finding : report.path("findings")) {
            boolean isIt = finding.path("id").asText().equals(cve);
            for (JsonNode alias : finding.path("aliases")) {
                isIt |= alias.asText().equals(cve);
            }
            if (isIt) {
                JsonNode reachability = finding.path("reachability");
                String verdict = reachability.path("verdict").asText();
                boolean isEndpointRight = answer.path("endpoint").asText().equals(reachability.path("endpoint").asText())
                        && answer.path("exposure").asText().equals(reachability.path("exposure").asText());
                String detail = verdict.equals("Reachable")
                        ? reachability.path("endpoint").asText() + ", " + reachability.path("exposure").asText()
                        : reachability.path("reason").asText();
                return new Result(app, cve, answer.path("reachable").asBoolean(), answer.path("why").asText(), verdict,
                        detail, isEndpointRight);
            }
        }
        throw new IllegalStateException(cve + " was not found in " + app);
    }

    private static String summary(List<Run> runs) {
        StringBuilder text = new StringBuilder("""
                | | Correct | Wrong | Unknown | Missed | False alarms | Endpoint and Exposure right |
                |---|---|---|---|---|---|---|
                """);
        for (Run run : runs) {
            List<Result> reached =
                    run.results().stream().filter(r -> r.truth() && r.verdict().equals("Reachable")).toList();
            long missed = run.count("Wrong", true);
            long falseAlarms = run.count("Wrong", false);
            text.append("| %s | %d of %d | %d | %d | %d | %d | %d of %d |%n".formatted(run.name(),
                    run.count("Correct", true) + run.count("Correct", false), run.results().size(), missed + falseAlarms,
                    run.count("Unknown", true) + run.count("Unknown", false), missed, falseAlarms,
                    reached.stream().filter(Result::isEndpointRight).count(), reached.size()));
        }
        return text.toString();
    }

    private static String markdown(List<Run> runs) {
        StringBuilder text = new StringBuilder("# Benchmark results\n\nMade by Benchmark.java on " + LocalDate.now() + ".\n\n"
                + summary(runs) + """

                Missed: the verdict was No path found, but the method can be reached. False alarms: the verdict was
                Reachable, but the method cannot be reached.
                """);
        for (boolean truth : new boolean[] {true, false}) {
            text.append(truth ? "\n## Can be reached\n\n" : "\n## Cannot be reached\n\n");
            text.append("| Application | Vulnerability | What the application does | Without the list | With the list |\n");
            text.append("|---|---|---|---|---|\n");
            for (int i = 0; i < runs.get(0).results().size(); i++) {
                Result without = runs.get(0).results().get(i);
                Result with = runs.get(1).results().get(i);
                if (without.truth() == truth) {
                    text.append("| ").append(String.join(" | ", without.app(), without.cve(), without.why(), cell(without),
                            cell(with))).append(" |\n");
                }
            }
        }
        return text.toString().replace("\r\n", "\n");
    }

    private static String cell(Result result) {
        return "**" + result.mark() + "**: " + result.verdict() + ". " + result.detail().replace("|", "\\|");
    }
}
