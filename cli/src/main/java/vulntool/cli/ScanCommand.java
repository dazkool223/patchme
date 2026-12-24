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
        footer = {"", "Dependency names and versions are sent to api.osv.dev, and the CVE ids found to api.first.org."})
class ScanCommand implements Callable<Integer> {
    @Parameters(index = "0", paramLabel = "SBOM", description = "A CycloneDX SBOM in JSON format.")
    private Path sbom;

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
        out.println(engine.analyze(sbom));
        return 0;
    }
}
