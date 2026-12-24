package vulntool.cli;

import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.HelpCommand;
import vulntool.engine.AnalysisException;
import vulntool.engine.DataSources;
import vulntool.engine.Engine;

@Command(name = "patchme", mixinStandardHelpOptions = true, version = "patchme 0.1.0",
        description = "Finds the dependency vulnerabilities that matter in a Spring Boot project.",
        subcommands = HelpCommand.class)
public class Main {
    static int run(Engine engine, PrintStream out, PrintStream err, String... args) {
        return new CommandLine(new Main())
                .addSubcommand(new ScanCommand(engine, out))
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
