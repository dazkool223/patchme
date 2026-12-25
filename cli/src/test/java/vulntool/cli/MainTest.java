package vulntool.cli;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vulntool.engine.Engine;
import vulntool.engine.RecordedSources;

class MainTest {
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final ByteArrayOutputStream err = new ByteArrayOutputStream();
    private String broken;

    /** Otherwise the help text has colour codes in it in some terminals. */
    @BeforeAll
    static void turnOffColours() {
        System.setProperty("picocli.ansi", "false");
    }

    @Test
    void printsTheJsonReportForAnSbom(@TempDir Path dir) throws Exception {
        Path sbom = dir.resolve("bom.json");
        try (InputStream sample = MainTest.class.getResourceAsStream("/sbom/mixed.json")) {
            Files.copy(sample, sbom);
        }

        int exitCode = run("scan", sbom.toString());

        assertThat(exitCode).isZero();
        assertThat(new ObjectMapper().readTree(out.toByteArray()).path("findings")).hasSize(2);
        assertThat(err.toString(StandardCharsets.UTF_8)).isEmpty();
    }

    @Test
    void warnsOnTheErrorStreamWhenLookupsFail(@TempDir Path dir) throws Exception {
        Path sbom = dir.resolve("bom.json");
        try (InputStream sample = MainTest.class.getResourceAsStream("/sbom/mixed.json")) {
            Files.copy(sample, sbom);
        }
        broken = "/v1/query";

        run("scan", sbom.toString());

        assertThat(new ObjectMapper().readTree(out.toByteArray()).path("findings")).isEmpty();
        assertThat(err.toString(StandardCharsets.UTF_8)).startsWith("Warning: 3 of 3 dependencies were not checked");
    }

    @Test
    void canLeaveOutTheMethodsCheckedByHand(@TempDir Path dir) throws Exception {
        Path sbom = dir.resolve("bom.json");
        try (InputStream sample = MainTest.class.getResourceAsStream("/sbom/mixed.json")) {
            Files.copy(sample, sbom);
        }

        assertThat(run("scan", "--no-hand-checked", sbom.toString())).isZero();
        assertThat(new ObjectMapper().readTree(out.toByteArray()).path("findings")).isNotEmpty();
    }

    @Test
    void explainsAFailureWithoutAStackTrace(@TempDir Path dir) throws Exception {
        int exitCode = run("scan", dir.resolve("gone.json").toString());

        assertThat(exitCode).isEqualTo(1);
        assertThat(out.size()).isZero();
        assertThat(err.toString(StandardCharsets.UTF_8)).contains("gone.json").doesNotContain("\tat ");
    }

    @Test
    void listsTheCommandsWhenNoneIsGiven() throws Exception {
        int exitCode = run();

        assertThat(exitCode).isEqualTo(2);
        assertThat(err.toString(StandardCharsets.UTF_8)).contains("Usage: patchme").contains("scan");
    }

    private int run(String... args) throws Exception {
        try (RecordedSources sources = new RecordedSources()) {
            if (broken != null) {
                sources.breakPath(broken);
            }
            return Main.run(new Engine(sources.sources()), new PrintStream(out, true, StandardCharsets.UTF_8),
                    new PrintStream(err, true, StandardCharsets.UTF_8), args);
        }
    }
}
