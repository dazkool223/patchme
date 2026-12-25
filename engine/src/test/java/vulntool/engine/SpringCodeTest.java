package vulntool.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Whether Call paths are followed the way Spring connects the code, when no line of code shows the connection. */
class SpringCodeTest {
    private static final String IMPORTS = """
            package app;
            import org.springframework.web.bind.annotation.*;
            import org.springframework.context.annotation.*;
            import org.springframework.stereotype.*;
            import org.apache.commons.text.StringSubstitutor;
            """;
    private static final String HEALTH = """
            @RestController
            class Health { @GetMapping("/health") String health() { return "ok"; } }
            """;

    @TempDir
    private Path dir;
    private RecordedSources sources;
    private TestJar jar;

    @BeforeEach
    void start() throws Exception {
        sources = new RecordedSources();
        jar = new TestJar(dir);
    }

    @AfterEach
    void stop() {
        sources.close();
    }

    @Test
    void followsAnInjectedInterface() throws Exception {
        assertReachable("GET /show", """
                @RestController
                class Web {
                    private final Renderer renderer;
                    Web(Renderer renderer) { this.renderer = renderer; }
                    @GetMapping("/show") Object show() { return renderer.render(); }
                }
                interface Renderer { Object render(); }
                @Service class TextRenderer implements Renderer {
                    public Object render() { return StringSubstitutor.createInterpolator(); }
                }
                """, "app.Web.show", "app.TextRenderer.render");
    }

    @Test
    void followsALibraryThatUsesTheVulnerableLibrary() throws Exception {
        jar.library("mail-1.0.jar", """
                package org.example.mail;
                public class Mails {
                    public Object write() { return org.apache.commons.text.StringSubstitutor.createInterpolator(); }
                }
                """);

        assertReachable("GET /show", """
                @RestController
                class Web { @GetMapping("/show") Object show() { return new org.example.mail.Mails().write(); } }
                """, "app.Web.show", "org.example.mail.Mails.write");
    }

    private static final String MAILER = "package org.example.mail; public interface Mailer { Object send(); }";

    @Test
    void followsABeanThatALibraryConfigures() throws Exception {
        jar.library("mail-1.0.jar", MAILER, """
                package org.example.mail;
                class TextMailer implements Mailer {
                    public Object send() { return org.apache.commons.text.StringSubstitutor.createInterpolator(); }
                }
                """, """
                package org.example.mail;
                @org.springframework.context.annotation.Configuration
                public class MailConfiguration {
                    @org.springframework.context.annotation.Bean Mailer mailer() { return new TextMailer(); }
                }
                """);

        assertReachable("GET /show", """
                @RestController
                class Web {
                    private org.example.mail.Mailer mailer;
                    @GetMapping("/show") Object show() { return mailer.send(); }
                }
                """, "app.Web.show", "org.example.mail.TextMailer.send");
    }

    /** As in an application that is built from several modules. The second bean is injected into the first. */
    @Test
    void followsBeansAndEndpointsInAModuleOfItsOwn() throws Exception {
        jar.library("shop-mail-1.0.jar", MAILER, """
                package org.example.mail;
                @org.springframework.stereotype.Service
                class TextMailer implements Mailer {
                    private Writer writer;
                    public Object send() { return writer.write(); }
                }
                """, "package org.example.mail; interface Writer { Object write(); }", """
                package org.example.mail;
                @org.springframework.stereotype.Component
                class TextWriter implements Writer {
                    public Object write() { return org.apache.commons.text.StringSubstitutor.createInterpolator(); }
                }
                """, """
                package org.example.mail;
                @org.springframework.web.bind.annotation.RestController
                class MailController {
                    private Mailer mailer;
                    @org.springframework.web.bind.annotation.GetMapping("/mail") Object mail() { return mailer.send(); }
                }
                """);

        assertReachable("GET /mail", HEALTH, "org.example.mail.MailController.mail", "org.example.mail.TextMailer.send",
                "org.example.mail.TextWriter.write");
    }

    /** What is not injected anywhere cannot be what the call runs. */
    @Test
    void doesNotFollowALibraryBeanThatNothingUses() throws Exception {
        jar.library("mail-1.0.jar", MAILER, """
                package org.example.mail;
                @org.springframework.stereotype.Service
                class TextMailer implements Mailer {
                    public Object send() { return org.apache.commons.text.StringSubstitutor.createInterpolator(); }
                }
                """);

        assertThat(scan(HEALTH).path("verdict").asText()).isEqualTo("No path found");
    }

    /** As code generated from an OpenAPI file does. */
    @Test
    void findsARouteThatIsMappedInAnInterface() throws Exception {
        assertReachable("GET /api/show", """
                @RequestMapping("/api") interface Api { @GetMapping("/show") Object show(String text); }
                @RestController class Web implements Api {
                    public Object show(String text) { return StringSubstitutor.createInterpolator(); }
                }
                """, "app.Web.show");
    }

    @Test
    void findsARouteThatIsMappedInASuperclass() throws Exception {
        jar.library("base-1.0.jar", """
                package org.example.base;
                public abstract class Base {
                    @org.springframework.web.bind.annotation.GetMapping("/show") public Object show() { return render(); }
                    protected abstract Object render();
                }
                """);

        assertReachable("GET /pages/show", """
                @RestController @RequestMapping("/pages") class Web extends org.example.base.Base {
                    protected Object render() { return StringSubstitutor.createInterpolator(); }
                }
                """, "org.example.base.Base.show", "app.Web.render");
    }

    @Test
    void findsAFunctionalRoute() throws Exception {
        assertReachable("Functional route app.Routes.show", """
                import org.springframework.web.servlet.function.*;
                @Configuration class Routes {
                    @Bean RouterFunction routes() { return RouterFunctions.route().GET("/show", this::show).build(); }
                    Object show(Object request) { return StringSubstitutor.createInterpolator(); }
                }
                """, "app.Routes.show");
    }

    /** The JDK makes the call, and calls inside the JDK are not followed. */
    @Test
    void followsLambdasThatTheJdkRuns() throws Exception {
        JsonNode reachability = scan("""
                @RestController class Web {
                    @GetMapping("/show") Object show(java.util.List<String> texts) {
                        return texts.stream().map(text -> StringSubstitutor.createInterpolator()).toList();
                    }
                }
                """);

        assertThat(reachability.path("verdict").asText()).isEqualTo("Reachable");
    }

    @Test
    void followsObjectsThatTheJdkRuns() throws Exception {
        assertReachable("GET /show", """
                @RestController class Web {
                    @GetMapping("/show") void show() {
                        java.util.concurrent.Executors.newCachedThreadPool().submit(new Job());
                    }
                }
                class Job implements Runnable {
                    public void run() { StringSubstitutor.createInterpolator(); }
                }
                """, "app.Web.show", "app.Job.run");
    }

    /** Filters, interceptors, converters and advice. */
    @Test
    void doesNotKnowWhenSpringCallsTheApplicationAroundEndpoints() throws Exception {
        JsonNode reachability = scan(HEALTH + """
                @Component class Audit implements org.springframework.web.servlet.HandlerInterceptor {
                    public Object preHandle() { return StringSubstitutor.createInterpolator(); }
                }
                """);

        assertUnknown(reachability, "Called by app.Audit.preHandle, which Spring or another library may run around the endpoints");
    }

    @Test
    void doesNotKnowWhenAnEndpointUsesReflection() throws Exception {
        JsonNode reachability = scan("""
                @RestController class Web {
                    @GetMapping("/run") Object run(String name) throws Exception {
                        return Class.forName(name).getMethod("run").invoke(null);
                    }
                }
                """);

        assertUnknown(reachability, "app.Web.run uses reflection, so what it calls is not known");
    }

    @Test
    void ignoresReflectionThatNoEndpointReaches() throws Exception {
        assertThat(scan(HEALTH + """
                class Unused {
                    Object run(String name) throws Exception { return Class.forName(name).getMethod("run").invoke(null); }
                }
                """).path("verdict").asText()).isEqualTo("No path found");
    }

    /** MyBatis and Feign write the code for such interfaces while the application runs. */
    @Test
    void doesNotKnowWhenTheCodeOfAnInterfaceIsGenerated() throws Exception {
        JsonNode reachability = scan("""
                interface Orders { Object find(); }
                @RestController class Web {
                    private Orders orders;
                    @GetMapping("/orders") Object orders() { return orders.find(); }
                }
                """);

        assertUnknown(reachability, "app.Web.orders calls app.Orders.find, and it is not known which code that runs");
    }

    private void assertReachable(String endpoint, String application, String... path) throws Exception {
        JsonNode reachability = scan(application);

        assertThat(reachability.path("verdict").asText()).as(reachability.toString()).isEqualTo("Reachable");
        assertThat(reachability.path("endpoint").asText()).isEqualTo(endpoint);
        List<String> expected = new ArrayList<>(List.of(path));
        expected.add("org.apache.commons.text.StringSubstitutor.createInterpolator");
        expected.add("org.apache.commons.text.lookup.StringLookupFactory.interpolatorStringLookup");
        List<String> actual = new ArrayList<>();
        reachability.path("callPath").forEach(step -> actual.add(step.asText()));
        assertThat(actual).isEqualTo(expected);
    }

    private static void assertUnknown(JsonNode reachability, String reason) {
        assertThat(reachability.path("verdict").asText()).as(reachability.toString()).isEqualTo("Unknown");
        assertThat(reachability.path("reason").asText()).isEqualTo(reason);
    }

    private JsonNode scan(String application) throws Exception {
        String imports = application.startsWith("import") ? application.substring(0, application.indexOf('\n') + 1) : "";
        String report = new Engine(sources.sources())
                .analyze(jar.build(IMPORTS + imports + application.substring(imports.length())));
        return new ObjectMapper().readTree(report).path("findings").get(0).path("reachability");
    }
}
