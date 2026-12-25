package vulntool.cli;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import picocli.CommandLine.Spec;
import vulntool.engine.Engine;

@Command(name = "scan",
        description = "Reports known vulnerabilities in a project's Maven dependencies as JSON, most urgent first.",
        footer = {"", "A JAR is only read, never run, and stays on this machine. Dependency names and versions are "
                + "sent to api.osv.dev, the CVE ids found to api.first.org, and the names of vulnerable libraries and "
                + "the checksums of those that do not name themselves to api.deps.dev. To find vulnerable methods "
                + "and what an upgrade breaks, fixes are read from github.com and library versions from "
                + "repo1.maven.org."})
class ScanCommand implements Callable<Integer> {
    @Parameters(index = "0", paramLabel = "FILE",
            description = "A built Spring Boot JAR or WAR, or a CycloneDX SBOM in JSON format.")
    private Path file;

    @Option(names = "--no-hand-checked", description = "Do not use the vulnerable methods that were checked by hand, "
            + "to see what is found without them.")
    private boolean withoutHandChecked;

    @Option(names = {"-h", "--help"}, usageHelp = true, description = "Show this help message and exit.")
    private boolean help;

    @Spec
    private CommandSpec spec;

    private final Engine engine;
    private final PrintStream out;

    ScanCommand(Engine engine, PrintStream out) {
        this.engine = engine;
        this.out = out;
    }

    @Override
    public Integer call() throws JsonProcessingException {
        String report = engine.analyze(file, !withoutHandChecked);
        out.println(report);
        // Not only in the report, which is often sent to a file.
        new ObjectMapper().readTree(report).path("warnings")
                .forEach(warning -> spec.commandLine().getErr().println("Warning: " + warning.asText()));
        return 0;
    }
}
