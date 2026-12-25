package vulntool.engine;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import sootup.core.signatures.MethodSignature;
import sootup.core.types.ClassType;
import sootup.java.core.JavaSootMethod;
import sootup.java.core.views.JavaView;

/**
 * How Jackson works inside, where the call graph alone sees too much. Jackson looks up what reads a class while it
 * runs, so in the graph anything that reads JSON seems to run all of its deserializers.
 */
final class Jackson {
    static final String FOLDER = "com/fasterxml/jackson/";
    private static final String DATABIND = "com.fasterxml.jackson.databind.";
    private static final String DESERIALIZERS = DATABIND + "deser.";
    private static final String TREE_DESERIALIZER = DESERIALIZERS + "std.JsonNodeDeserializer";
    private static final Set<String> READERS = Set.of(DATABIND + "ObjectMapper", DATABIND + "ObjectReader");
    private static final Set<String> READ_A_TREE =
            Set.of("readTree", "_readTreeAndClose", "_bindAsTree", "_bindAsTreeOrNull");
    private static final Set<String> FIND_A_DESERIALIZER = Set.of("_findRootDeserializer", "_findTreeDeserializer");
    /** Those that the methods above call, in different versions of Jackson. */
    private static final Set<String> RUN_A_DESERIALIZER = Set.of("readRootValue", "deserialize", "_readValue",
            "_readMapAndClose", "_unwrapAndDeserialize");

    /** With one of these, reading a tree fills an existing object instead. */
    private static final List<String> UPDATE = List.of("readerForUpdating", "withValueToUpdate");

    /**
     * Code that only runs for classes with an annotation.
     *
     * @param signs text in every class that can turn it on: with the annotation, or with code that stands in for it
     * @param code classes, or single methods
     */
    private record Feature(String annotation, List<String> signs, Set<String> code) {
    }

    private static final List<Feature> FEATURES = List.of(
            new Feature("@JsonUnwrapped",
                    List.of(FOLDER + "annotation/JsonUnwrapped", "findUnwrappingNameTransformer",
                            "UnwrappedPropertyHandler"),
                    Set.of(DESERIALIZERS + "impl.UnwrappedPropertyHandler")),
            new Feature("@JsonIdentityInfo",
                    List.of(FOLDER + "annotation/JsonIdentityInfo", "findObjectIdInfo", "ObjectIdInfo",
                            "ObjectIdReader", "ReadableObjectId"),
                    Set.of(DESERIALIZERS + "impl.ObjectIdValueProperty", DESERIALIZERS + "impl.ReadableObjectId",
                            DESERIALIZERS + "std.CollectionDeserializer$CollectionReferring",
                            DESERIALIZERS + "std.CollectionDeserializer$CollectionReferringAccumulator",
                            DESERIALIZERS + "std.MapDeserializer$MapReferring",
                            DESERIALIZERS + "std.MapDeserializer$MapReferringAccumulator",
                            DESERIALIZERS + "std.MapDeserializer.handleUnresolvedReference")));

    private final List<Feature> unused;
    private final boolean canUpdate;
    private final List<MethodSignature> treeDeserializer;

    Jackson(JavaView view, AppCode code) {
        // What cannot be read could use anything.
        this.unused = code.unreadable().isEmpty() ? FEATURES.stream()
                .filter(feature -> feature.signs().stream().noneMatch(code.signsOfJackson()::contains)).toList()
                : List.of();
        this.canUpdate = !code.unreadable().isEmpty() || UPDATE.stream().anyMatch(code.signsOfJackson()::contains);
        this.treeDeserializer = view.getClass(view.getIdentifierFactory().getClassType(TREE_DESERIALIZER)).stream()
                .flatMap(type -> type.getMethods().stream())
                .filter(m -> m.isConcrete() && Set.of("deserialize", "getDeserializer").contains(m.getName()))
                .map(JavaSootMethod::getSignature).toList();
    }

    static Set<String> signs() {
        Set<String> signs = new HashSet<>(UPDATE);
        FEATURES.forEach(feature -> signs.addAll(feature.signs()));
        return signs;
    }

    /** The annotation that a method needs to run, if nothing in the application uses it. Otherwise null. */
    String missingAnnotation(String className, String method) {
        return unused.stream()
                .filter(f -> f.code().contains(className) || f.code().contains(className + "." + method))
                .map(Feature::annotation).findFirst().orElse(null);
    }

    boolean canRun(MethodSignature method) {
        return unused.isEmpty()
                || missingAnnotation(method.getDeclClassType().getFullyQualifiedName(), method.getName()) == null;
    }

    /**
     * What really runs when code that reads JSON as a tree looks up and runs a deserializer: always the one for trees.
     * An application can replace that one, which is very rare, and then this does not see it.
     *
     * @return null if this is another call
     */
    Stream<MethodSignature> treeCall(MethodSignature caller, MethodSignature called) {
        if (treeDeserializer.isEmpty() || !READ_A_TREE.contains(caller.getName())
                || !READERS.contains(caller.getDeclClassType().getFullyQualifiedName())) {
            return null;
        }
        return FIND_A_DESERIALIZER.contains(called.getName()) || !canUpdate && called.getName().equals("_bind")
                ? Stream.empty()
                : RUN_A_DESERIALIZER.contains(called.getName()) ? treeDeserializer.stream() : null;
    }

    /** Created while Jackson starts, so the graph does not see it when the lookup is left out. */
    Stream<ClassType> created() {
        return treeDeserializer.stream().map(MethodSignature::getDeclClassType).distinct();
    }
}
