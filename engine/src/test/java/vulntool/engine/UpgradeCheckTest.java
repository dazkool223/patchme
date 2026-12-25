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

/** An application that uses org.example:pages 1.0, which 1.6 fixes. Each test changes something else in 1.6. */
class UpgradeCheckTest {
    @TempDir
    private Path dir;
    private RecordedSources sources;
    private TestJar jar;

    @BeforeEach
    void start() throws Exception {
        sources = new RecordedSources();
        sources.publishVersions("org.example:pages:1.0", "org.example:pages:1.6");
        jar = new TestJar(dir);
    }

    @AfterEach
    void stop() {
        sources.close();
    }

    @Test
    void namesTheCallThatBreaksWithTheOldAndNewSignature() throws Exception {
        JsonNode check = check("public class Pages { public String format(String text) { return text; } }",
                "public class Pages { public String format(String text, int width) { return text; } }", """
                class Web {
                    String show() {
                        return new org.example.Pages().format("a");
                    }
                }
                """);

        assertThat(check.path("result").asText()).isEqualTo("Breaking changes found");
        assertThat(check.path("breakingChanges")).hasSize(1);
        JsonNode change = check.path("breakingChanges").get(0);
        assertThat(change.path("change").asText()).isEqualTo("Signature changed");
        assertThat(change.path("class").asText()).isEqualTo("app.Web");
        assertThat(change.path("method").asText()).isEqualTo("show");
        assertThat(change.path("line").asInt()).isEqualTo(4);
        assertThat(change.path("before").asText())
                .isEqualTo("public java.lang.String org.example.Pages.format(java.lang.String)");
        assertThat(change.path("after").get(0).asText())
                .isEqualTo("public java.lang.String org.example.Pages.format(java.lang.String, int)");
    }

    @Test
    void leavesOutChangesThatTheApplicationDoesNotUse() throws Exception {
        JsonNode check = check(
                "public class Pages { public void used() { } public void other() { } public static class Gone { } }",
                "public class Pages { public void used() { } }",
                "class Web { void show() { new org.example.Pages().used(); } }");

        assertThat(check.path("result").asText()).isEqualTo("No breaking changes found");
        assertThat(check.path("breakingChanges")).isEmpty();
    }

    @Test
    void findsWhatIsGone() throws Exception {
        assertChanges("""
                public class Pages {
                    public static int size;
                    public void close() { }
                    public static class Old { }
                }
                """, "public class Pages { }", """
                class Web {
                    org.example.Pages.Old old;
                    void close() { new org.example.Pages().close(); }
                    int size() { return org.example.Pages.size; }
                    Runnable reference(org.example.Pages pages) { return pages::close; }
                }
                """,
                "null: Class removed: org.example.Pages$Old -> []",
                "close: Method removed: public void org.example.Pages.close() -> []",
                "reference: Method removed: public void org.example.Pages.close() -> []",
                "size: Field removed: public static int org.example.Pages.size -> []");
    }

    @Test
    void showsWhereAClassWentThatMovedToAnotherPackage() throws Exception {
        jar.library("pages-1.0.jar", "package org.example; public class Pages { public void close() { } }");
        publish("package org.example.core; public class Pages { public void close() { } }");

        assertThat(changes(scan("class Web { void close() { new org.example.Pages().close(); } }"))).containsExactly(
                "close: Class removed: org.example.Pages -> [org.example.core.Pages]");
    }

    @Test
    void findsAClassThatIsGoneAndOnlyHadStaticMembersInUse() throws Exception {
        assertChanges("""
                public class Pages {
                    public static class Old { public static int size; public static void close() { } }
                }
                """, "public class Pages { }", """
                class Web {
                    void close() { org.example.Pages.Old.close(); }
                    int size() { return org.example.Pages.Old.size; }
                }
                """,
                "close: Class removed: org.example.Pages$Old -> []",
                "size: Class removed: org.example.Pages$Old -> []");
    }

    @Test
    void acceptsAnotherResultIfWhatIsDoneWithItStillFits() throws Exception {
        assertChanges("""
                public class Pages {
                    public interface Code { int number(); }
                    public static class Status implements Code {
                        public int number() { return 1; }
                        public String text() { return ""; }
                    }
                    public Status status() { return null; }
                }
                """, """
                public class Pages {
                    public interface Code { int number(); }
                    public static class Status implements Code {
                        public int number() { return 1; }
                        public String text() { return ""; }
                    }
                    public Code status() { return null; }
                }
                """, """
                class Web {
                    void ignored(org.example.Pages pages) { pages.status(); }
                    int number(org.example.Pages pages) { return pages.status().number(); }
                    Object stored(org.example.Pages pages) { org.example.Pages.Status s = pages.status(); return s; }
                    String text(org.example.Pages pages) { return pages.status().text(); }
                }
                """,
                "stored: Signature changed: public org.example.Pages$Status org.example.Pages.status() -> "
                        + "[public org.example.Pages$Code org.example.Pages.status()]",
                "text: Signature changed: public org.example.Pages$Status org.example.Pages.status() -> "
                        + "[public org.example.Pages$Code org.example.Pages.status()]");
    }

    @Test
    void findsAnOverriddenMethodWhoseParametersAreWider() throws Exception {
        assertChanges("public class Pages { protected void open(String page) { } }",
                "public class Pages { protected void open(CharSequence page) { } }",
                "class Web extends org.example.Pages { protected void open(String page) { } }",
                "open: Signature changed: protected void org.example.Pages.open(java.lang.String) -> "
                        + "[protected void org.example.Pages.open(java.lang.CharSequence)]");
    }

    @Test
    void checksTheLibrariesThatSpringBootMovesAlong() throws Exception {
        publishSpringBoot("1.0", "1.6");

        assertThat(changes(scan(CLOSES_A_PAGE, "org.springframework.boot:spring-boot"))).containsExactly(
                "close: Method removed: public void org.example.Pages.close() -> []");
    }

    /** Then the project gives the version itself, and that wins. */
    @Test
    void leavesOutALibraryThatIsNotAtTheVersionOfSpringBoot() throws Exception {
        publishSpringBoot("1.2", "1.6");

        JsonNode check = scan(CLOSES_A_PAGE, "org.springframework.boot:spring-boot");

        assertThat(check.path("result").asText()).isEqualTo("No breaking changes found");
        assertThat(check.path("reason").isNull()).isTrue();
    }

    @Test
    void doesNotKnowWhatSpringBootMovesWithoutItsList() throws Exception {
        publishSpringBoot("1.0", "1.6");
        sources.publishFile("/maven/org/example/pages-bom/1.6/pages-bom-1.6.pom", "not a pom".getBytes());

        JsonNode check = scan(CLOSES_A_PAGE, "org.springframework.boot:spring-boot");

        assertThat(check.path("result").asText()).isEqualTo("Unknown");
        assertThat(check.path("reason").asText()).isEqualTo("The versions that Spring Boot 3.5.14 sets are not known: "
                + "org.example:pages-bom:1.6 could not be read");
    }

    private static final String CLOSES_A_PAGE = "class Web { void close() { new org.example.Pages().close(); } }";

    /** Spring Boot 3.4.1 in use and 3.5.14, which both take the version of pages from its list of versions. */
    private void publishSpringBoot(String pagesBefore, String pagesAfter) throws Exception {
        String boot = "package org.springframework.boot; public class SpringApplication { }";
        jar.library("spring-boot-3.4.1.jar", boot);
        jar.library("pages-1.0.jar", "package org.example; public class Pages { public void close() { } }");
        publish("package org.example; public class Pages { }");
        String name = "/maven/org/springframework/boot/spring-boot";
        sources.publishVersions("org.springframework.boot:spring-boot:3.5.14");
        sources.publishFile(name + "/3.5.14/spring-boot-3.5.14.jar", jar.otherLibrary(boot));
        for (String[] version : new String[][] {{"3.4.1", pagesBefore}, {"3.5.14", pagesAfter}}) {
            sources.publishFile(name + "-dependencies/" + version[0] + "/spring-boot-dependencies-" + version[0] + ".pom", """
                    <project><properties><pages.version>%s</pages.version></properties>
                      <dependencyManagement><dependencies><dependency>
                        <groupId>org.example</groupId><artifactId>pages-bom</artifactId>
                        <version>${pages.version}</version><type>pom</type><scope>import</scope>
                      </dependency></dependencies></dependencyManagement></project>
                    """.formatted(version[1]).getBytes());
            sources.publishFile("/maven/org/example/pages-bom/" + version[1] + "/pages-bom-" + version[1] + ".pom", """
                    <project><parent><groupId>org.example</groupId><version>%s</version></parent>
                      <dependencyManagement><dependencies><dependency>
                        <groupId>${project.groupId}</groupId><artifactId>pages</artifactId>
                        <version>${project.version}</version>
                      </dependency></dependencies></dependencyManagement></project>
                    """.formatted(version[1]).getBytes());
        }
    }

    @Test
    void findsNewLimitsOnUse() throws Exception {
        assertChanges("""
                public class Pages {
                    public void hidden() { }
                    public static void unbound() { }
                    public int count;
                    public void read() { }
                }
                """, """
                public abstract class Pages {
                    void hidden() { }
                    public void unbound() { }
                    public final int count = 1;
                    public void read() throws java.io.IOException { }
                }
                """, """
                class Web {
                    Object create() { return new org.example.Pages(); }
                    void hidden(org.example.Pages pages) { pages.hidden(); }
                    void read(org.example.Pages pages) { pages.read(); }
                    void readAndCatch(org.example.Pages pages) { try { pages.read(); } catch (Exception e) { } }
                    void readAndThrow(org.example.Pages pages) throws Exception { pages.read(); }
                    void unbound() { org.example.Pages.unbound(); }
                    void write(org.example.Pages pages) { pages.count = 2; }
                }
                """,
                "create: Now abstract: public class org.example.Pages -> [public abstract class org.example.Pages]",
                "hidden: No longer accessible: public void org.example.Pages.hidden() -> [void org.example.Pages.hidden()]",
                "read: Throws a new checked exception: public void org.example.Pages.read() -> "
                        + "[public void org.example.Pages.read() throws java.io.IOException]",
                "unbound: No longer static: public static void org.example.Pages.unbound() -> "
                        + "[public void org.example.Pages.unbound()]",
                "write: Now final: public int org.example.Pages.count -> [public final int org.example.Pages.count]");
    }

    /** The application is built again after an upgrade, so what still compiles does not break. */
    @Test
    void acceptsChangesThatStillCompile() throws Exception {
        assertChanges("""
                public class Pages {
                    public void format(String text) { }
                    public Object find() { return null; }
                    public void save() { }
                    public void add(int size) { }
                    public void all(String text) { }
                    public void moved() { }
                }
                """, """
                public class Pages extends Base {
                    public void format(CharSequence text) { }
                    public String find() { return null; }
                    public boolean save() { return true; }
                    public void add(long size) { }
                    public void all(String... text) { }
                }
                class Base { public void moved() { } }
                """, """
                class Web {
                    Object all(org.example.Pages pages) {
                        pages.format("a");
                        pages.save();
                        pages.add(1);
                        pages.all("a");
                        pages.moved();
                        return pages.find();
                    }
                }
                """);
    }

    @Test
    void findsWhatBreaksClassesThatExtendTheLibrary() throws Exception {
        assertChanges("""
                public class Pages {
                    public interface Listener { void opened(String page); }
                    public interface Filter { boolean accept(String page); }
                    public static class Base { protected void start() { } protected void stop() { } }
                    public static class Open { }
                }
                """, """
                public class Pages {
                    public interface Listener { void opened(String page); void closed(); default void moved() { } }
                    public interface Filter { boolean accept(String page, int number); }
                    public static class Base { protected final void start() { } }
                    public static final class Open { }
                }
                """, """
                class Web {
                    org.example.Pages.Filter filter() { return page -> true; }
                    static class A implements org.example.Pages.Listener { public void opened(String page) { } }
                    static class B extends org.example.Pages.Base {
                        protected void start() { }
                        protected void stop() { }
                    }
                    static class C extends org.example.Pages.Open { }
                }
                """,
                "filter: Signature changed: public abstract boolean org.example.Pages$Filter.accept(java.lang.String) -> "
                        + "[public abstract boolean org.example.Pages$Filter.accept(java.lang.String, int)]",
                "null: New method to implement: null -> [public abstract void org.example.Pages$Listener.closed()]",
                "start: Now final: protected void org.example.Pages$Base.start() -> "
                        + "[protected final void org.example.Pages$Base.start()]",
                "stop: Overridden method removed: protected void org.example.Pages$Base.stop() -> []",
                "null: Now final: public class org.example.Pages$Open -> [public final class org.example.Pages$Open]");
    }

    @Test
    void acceptsGenericClassesThatDoNotChange() throws Exception {
        String same = """
                public class Pages {
                    public interface Reader<T> { T read(T page); }
                    public static abstract class Base<T extends Comparable<T>> { public abstract int order(T page); }
                }
                """;
        assertChanges(same, same, """
                class Web implements org.example.Pages.Reader<String> {
                    public String read(String page) { return page; }
                    static class Order extends org.example.Pages.Base<String> {
                        public int order(String page) { return 1; }
                    }
                    org.example.Pages.Reader<String> reader() { return String::trim; }
                }
                """);
    }

    @Test
    void doesNotKnowWhenTheNewVersionCannotBeRead() throws Exception {
        jar.library("pages-1.0.jar", "package org.example; public class Pages { public void close() { } }");
        String application = "class Web { void close() { new org.example.Pages().close(); } }";

        JsonNode missing = scan(application);
        sources.breakPath("/maven");
        JsonNode broken = scan(application);

        assertThat(missing.path("result").asText()).isEqualTo("Unknown");
        assertThat(missing.path("reason").asText()).isEqualTo("org.example:pages:1.6 is not on Maven Central");
        assertThat(broken.path("result").asText()).isEqualTo("Unknown");
        assertThat(broken.path("reason").asText())
                .isEqualTo("org.example:pages:1.6 could not be downloaded: Maven Central answered 500");
    }

    @Test
    void saysWhenTheNewVersionNeedsALibraryThatIsNotThere() throws Exception {
        jar.library("pages-1.0.jar", "package org.example; public class Pages { public void close() { } }");
        TestJar other = new TestJar(java.nio.file.Files.createDirectory(dir.resolve("needs")));
        other.library("base-1.0.jar", "package base; public class Base { public void close() { } }");
        sources.publishFile("/maven/org/example/pages/1.6/pages-1.6.jar",
                other.otherLibrary("package org.example; public class Pages extends base.Base { }"));

        JsonNode check = scan("class Web { void close() { new org.example.Pages().close(); } }");

        assertThat(check.path("result").asText()).isEqualTo("Unknown");
        assertThat(check.path("reason").asText())
                .isEqualTo("The new version needs classes that the application does not have yet: base.Base");
    }

    @Test
    void saysThatBehaviourIsNotCheckedAndDownloadsEachVersionOnce() throws Exception {
        String pages = "public class Pages { public void close() { } }";
        check(pages, pages, "class Web { void close() { new org.example.Pages().close(); } }");

        assertThat(report.path("upgradeCheckLimits").asText()).contains("Changes in behaviour are not detected");
        assertThat(sources.requestsFor("/maven/org/example/pages/1.6/pages-1.6.jar")).isEqualTo(1);
    }

    private JsonNode report;

    private void assertChanges(String before, String after, String application, String... changes) throws Exception {
        JsonNode check = check(before, after, application);
        assertThat(changes(check)).containsExactlyInAnyOrder(changes);
        assertThat(check.path("reason").isNull()).as(check.path("reason").asText()).isTrue();
        assertThat(check.path("result").asText())
                .isEqualTo(changes.length == 0 ? "No breaking changes found" : "Breaking changes found");
    }

    private JsonNode check(String before, String after, String application) throws Exception {
        jar.library("pages-1.0.jar", "package org.example;\n" + before);
        publish("package org.example;\n" + after);
        return scan(application);
    }

    private void publish(String code) throws Exception {
        sources.publishFile("/maven/org/example/pages/1.6/pages-1.6.jar", jar.otherLibrary(code));
    }

    /** With an endpoint, so that the call paths are looked for as well. */
    private JsonNode scan(String application) throws Exception {
        return scan(application, "org.example:pages");
    }

    /** @return what the report says about the upgrade of a library */
    private JsonNode scan(String application, String library) throws Exception {
        Path file = jar.build("package app;\n" + application + """
                @org.springframework.web.bind.annotation.RestController class Endpoints {
                    @org.springframework.web.bind.annotation.GetMapping("/a") void a() { }
                }
                """);
        report = new ObjectMapper().readTree(new Engine(sources.sources()).analyze(file));
        for (JsonNode upgrade : report.path("upgrades")) {
            if (upgrade.path("packages").toString().contains("\"" + library + "\"")) {
                return upgrade.path("codeCheck");
            }
        }
        throw new AssertionError("No upgrade in " + report);
    }

    private static List<String> changes(JsonNode check) {
        List<String> changes = new ArrayList<>();
        for (JsonNode change : check.path("breakingChanges")) {
            List<String> after = new ArrayList<>();
            change.path("after").forEach(signature -> after.add(signature.asText()));
            changes.add(change.path("method").asText() + ": " + change.path("change").asText() + ": "
                    + change.path("before").asText() + " -> " + after);
        }
        return changes;
    }
}
