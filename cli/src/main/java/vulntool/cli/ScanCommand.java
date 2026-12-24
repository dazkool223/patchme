package vulntool.cli;

import java.io.PrintStream;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Parameters;
import vulntool.engine.Engine;

@Command(name = "scan",
        description = "Reports known vulnerabilities in a project's Maven dependencies as JSON, most urgent first.",
        footer = {"", "A JAR is only read, never run, and stays on this machine. Dependency names and versions are "
                + "sent to api.osv.dev, the CVE ids found to api.first.org, and the checksums of libraries that do "
                + "not name themselves to api.deps.dev."})
class ScanCommand implements Callable<Integer> {
    @Parameters(index = "0", paramLabel = "FILE",
            description = "A built Spring Boot JAR or WAR, or a CycloneDX SBOM in JSON format.")
    private Path file;

    @Option(names = {"-h", "--help"}, usageHelp = true, description = "Show this help message and exit.")
    private boolean help;

    private final Engine engine;
    private final PrintStream out;

    ScanCommand(Engine engine, PrintStream out) {
        this.engine = engine;
        this.out = out;
    }

    @Override
    public Integer call() {
        out.println(engine.analyze(file));
        return 0;
    }
}
