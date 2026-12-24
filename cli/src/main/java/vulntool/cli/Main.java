package vulntool.cli;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Parameters;
import vulntool.engine.AnalysisException;
import vulntool.engine.DataSources;
import vulntool.engine.Engine;

@Command(name = "vuln-tool", mixinStandardHelpOptions = true, version = "vuln-tool 0.1.0",
        description = "Reports known vulnerabilities in a project's Maven dependencies as JSON.",
        footer = {"", "Dependency names and versions are sent to api.osv.dev, and the CVE ids found to api.first.org."})
public class Main implements Callable<Integer> {
    @Parameters(index = "0", paramLabel = "SBOM", description = "A CycloneDX SBOM in JSON format.")
    private Path sbom;

    private final Engine engine;
    private final PrintStream out;

    private Main(Engine engine, PrintStream out) {
        this.engine = engine;
        this.out = out;
    }

    @Override
    public Integer call() {
        out.println(engine.analyze(sbom));
        return 0;
    }

    static int run(Engine engine, PrintStream out, PrintStream err, String... args) {
        return new CommandLine(new Main(engine, out))
                .setOut(new PrintWriter(out, true))
                .setErr(new PrintWriter(err, true))
                .setExecutionExceptionHandler((e, command, parsed) -> {
                    if (e instanceof AnalysisException) {
                        command.getErr().println("Error: " + e.getMessage());
                        return 1;
                    }
                    throw e;
                })
                .execute(args);
    }

    public static void main(String[] args) {
        // JSON is UTF-8 whatever the console's code page is.
        PrintStream out = new PrintStream(new FileOutputStream(FileDescriptor.out), true, StandardCharsets.UTF_8);
        System.exit(run(new Engine(DataSources.PUBLIC), out, System.err, args));
    }
}
