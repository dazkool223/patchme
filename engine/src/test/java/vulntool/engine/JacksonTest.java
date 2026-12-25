package vulntool.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vulntool.engine.Reachability.Verdict;

/** With the real Jackson, because the rules are about how it works inside. */
class JacksonTest {
    private static final String DATABIND = "com.fasterxml.jackson.databind.";
    private static final VulnerableMethod PATH = method("ext.NioPathDeserializer", "deserialize");
    private static final VulnerableMethod TREE = method("deser.std.JsonNodeDeserializer", "deserialize");
    private static final VulnerableMethod UNWRAPPED =
            method("deser.impl.UnwrappedPropertyHandler", "processUnwrapped");
    private static final VulnerableMethod REFERENCES =
            method("deser.std.MapDeserializer$MapReferringAccumulator", "resolveForwardReference");

    @TempDir
    Path dir;
    private TestJar jar;

    @BeforeEach
    void start() throws Exception {
        jar = new TestJar(dir);
        jar.libraryOf(JsonFactory.class);
        jar.libraryOf(JsonUnwrapped.class);
        jar.libraryOf(ObjectMapper.class);
    }

    @Test
    void readsATreeWithoutTheOtherDeserializers() throws Exception {
        Map<VulnerableMethod, Reachability> found = scan("""
                ObjectMapper mapper = new ObjectMapper();
                mapper.readTree(json);
                mapper.readTree(mapper.createParser(json));
                mapper.reader().readTree(json);
                """, "public String text;");

        assertThat(found.get(TREE).verdict()).isEqualTo(Verdict.REACHABLE);
        assertThat(found.get(PATH).verdict()).isEqualTo(Verdict.NO_PATH_FOUND);
    }

    @Test
    void stillFollowsATreeThatFillsAnObject() throws Exception {
        Map<VulnerableMethod, Reachability> found = scan(
                "new ObjectMapper().readerForUpdating(new Data()).readTree(json);", "public java.nio.file.Path path;");

        assertThat(found.get(PATH).verdict()).isEqualTo(Verdict.REACHABLE);
    }

    @Test
    void stillFollowsWhatFillsAClass() throws Exception {
        Map<VulnerableMethod, Reachability> found = scan("""
                new ObjectMapper().readTree(json);
                new ObjectMapper().readValue(json, Data.class);
                """, "public java.nio.file.Path path;");

        assertThat(found.get(PATH).verdict()).isEqualTo(Verdict.REACHABLE);
        for (VulnerableMethod unused : Set.of(UNWRAPPED, REFERENCES)) {
            assertThat(found.get(unused).verdict()).isEqualTo(Verdict.NO_PATH_FOUND);
        }
        assertThat(found.get(UNWRAPPED).reason())
                .isEqualTo("It only runs for classes that use @JsonUnwrapped, and none was found");
        assertThat(found.get(REFERENCES).reason())
                .isEqualTo("It only runs for classes that use @JsonIdentityInfo, and none was found");
    }

    @Test
    void followsAnAnnotationThatTheApplicationUses() throws Exception {
        Map<VulnerableMethod, Reachability> found = scan("new ObjectMapper().readValue(json, Data.class);",
                "@com.fasterxml.jackson.annotation.JsonUnwrapped public Data inner;");

        assertThat(found.get(UNWRAPPED).verdict()).isEqualTo(Verdict.REACHABLE);
        assertThat(found.get(REFERENCES).verdict()).isEqualTo(Verdict.NO_PATH_FOUND);
    }

    @Test
    void followsAnAnnotationThatALibraryUses() throws Exception {
        jar.library("model-1.0.jar", """
                package model;
                import com.fasterxml.jackson.annotation.*;
                @JsonIdentityInfo(generator = ObjectIdGenerators.IntSequenceGenerator.class)
                public class Node { public java.util.Map<String, Node> next; }
                """);

        Map<VulnerableMethod, Reachability> found =
                scan("new ObjectMapper().readValue(json, model.Node.class);", "public String text;");

        assertThat(found.get(REFERENCES).verdict()).isEqualTo(Verdict.REACHABLE);
        assertThat(found.get(UNWRAPPED).verdict()).isEqualTo(Verdict.NO_PATH_FOUND);
    }

    private Map<VulnerableMethod, Reachability> scan(String code, String field) throws Exception {
        Path app = jar.build("""
                package app;
                import com.fasterxml.jackson.databind.ObjectMapper;
                import org.springframework.web.bind.annotation.*;
                @RestController public class Api {
                    @GetMapping("/read") void read(String json) throws Exception {
                        %s
                    }
                    public static class Data { %s }
                }
                """.formatted(code, field));
        try (AppCode opened = AppCode.open(app, Limits.DEFAULT)) {
            Map<Set<VulnerableMethod>, Reachability> found = CallPaths.load(opened)
                    .find(Set.of(Set.of(PATH), Set.of(TREE), Set.of(UNWRAPPED), Set.of(REFERENCES)));
            return Map.of(PATH, found.get(Set.of(PATH)), TREE, found.get(Set.of(TREE)),
                    UNWRAPPED, found.get(Set.of(UNWRAPPED)), REFERENCES, found.get(Set.of(REFERENCES)));
        }
    }

    private static VulnerableMethod method(String className, String name) {
        return new VulnerableMethod(DATABIND + className, name);
    }
}
