package vulntool.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import sootup.callgraph.invokedynamic.DynamicInvokeResolver;
import sootup.core.jimple.common.constant.EnumConstant;
import sootup.core.jimple.common.constant.StringConstant;
import sootup.core.jimple.common.expr.JDynamicInvokeExpr;
import sootup.core.jimple.common.stmt.InvokableStmt;
import sootup.core.model.MethodModifier;
import sootup.core.signatures.MethodSignature;
import sootup.java.core.AnnotationUsage;
import sootup.java.core.HasAnnotation;
import sootup.java.core.JavaSootClass;
import sootup.java.core.JavaSootMethod;
import sootup.java.core.views.JavaView;

/**
 * An HTTP route that the application handles.
 *
 * @param route such as GET /orders/{id}, or ANY if the method is not limited
 */
record Endpoint(String route, MethodSignature method) {
    private static final String PACKAGE = "org.springframework.web.bind.annotation.";
    private static final List<String> MAPPINGS = List.of(
            "GetMapping", "PostMapping", "PutMapping", "DeleteMapping", "PatchMapping", "RequestMapping");
    private static final Set<String> HANDLERS = Set.of(
            "org.springframework.web.servlet.function.HandlerFunction",
            "org.springframework.web.reactive.function.server.HandlerFunction");

    /** Also finds mappings that the controller inherits, such as from an interface that was generated from OpenAPI. */
    static Stream<Endpoint> in(JavaSootClass controller, JavaView view) {
        if (controller.isInterface() || controller.isAbstract()) {
            return Stream.empty();
        }
        List<JavaSootClass> types = Beans.supertypes(view, controller.getType()).stream()
                .filter(type -> !type.getFullyQualifiedName().startsWith("java."))
                .flatMap(type -> view.getClass(type).stream()).toList();
        String prefix = types.stream().flatMap(Endpoint::mapping).map(Endpoint::pathOf).findFirst().orElse("");
        List<Endpoint> endpoints = new ArrayList<>();
        List<JavaSootMethod> seen = new ArrayList<>();
        for (JavaSootClass type : types) {
            for (JavaSootMethod method : type.getMethods()) {
                // Those that the compiler adds only call the real one. Overridden ones come after the one that runs.
                if (!method.isConcrete() || MethodModifier.isSynthetic(method.getModifiers())
                        || seen.stream().anyMatch(m -> m.getSubSignature().equals(method.getSubSignature()))) {
                    continue;
                }
                seen.add(method);
                Stream.concat(Stream.of(method), types.stream().flatMap(t -> t.getMethods().stream())
                                .filter(m -> CallbackGraph.isSame(m, method)))
                        .flatMap(Endpoint::mapping).findFirst().ifPresent(mapping -> endpoints.add(new Endpoint(
                                verbOf(mapping) + " " + join(prefix, pathOf(mapping)), method.getSignature())));
            }
        }
        return endpoints.stream();
    }

    /** Routes that are written as code, not as annotations. Their paths are not read. */
    static Stream<Endpoint> functionalIn(JavaSootMethod method) {
        if (!method.isConcrete()) {
            return Stream.empty();
        }
        return method.getBody().getStmts().stream()
                .filter(InvokableStmt.class::isInstance).map(InvokableStmt.class::cast)
                .flatMap(call -> call.getInvokeExpr().stream())
                .filter(JDynamicInvokeExpr.class::isInstance).map(JDynamicInvokeExpr.class::cast)
                .filter(lambda -> HANDLERS.contains(lambda.getMethodSignature().getType().toString()))
                .flatMap(lambda -> DynamicInvokeResolver.bootstrapMethodHandles().resolve(lambda).stream())
                .map(target -> new Endpoint("Functional route " + method.getDeclClassType().getFullyQualifiedName() + "."
                        + (target.method().getName().startsWith("lambda$") ? method.getName() : target.method().getName()), target.method()));
    }

    private static Stream<AnnotationUsage> mapping(HasAnnotation annotated) {
        Stream.Builder<AnnotationUsage> found = Stream.builder();
        for (AnnotationUsage annotation : annotated.getAnnotations()) {
            String name = annotation.getAnnotation().getFullyQualifiedName();
            if (name.startsWith(PACKAGE) && MAPPINGS.contains(name.substring(PACKAGE.length()))) {
                found.add(annotation);
            }
        }
        return found.build();
    }

    private static String verbOf(AnnotationUsage mapping) {
        String name = mapping.getAnnotation().getClassName();
        if (!name.equals("RequestMapping")) {
            return name.replace("Mapping", "").toUpperCase(Locale.ROOT);
        }
        return first(mapping.getValues(), "method") instanceof EnumConstant verb ? verb.getValue() : "ANY";
    }

    private static String pathOf(AnnotationUsage mapping) {
        Object path = first(mapping.getValues(), "value");
        if (path == null) {
            path = first(mapping.getValues(), "path");
        }
        return path instanceof StringConstant text ? text.getValue() : "";
    }

    /** A list, or one value where the source left out the braces. */
    private static Object first(Map<String, Object> values, String name) {
        Object value = values.get(name);
        return value instanceof List<?> list ? list.stream().findFirst().orElse(null) : value;
    }

    private static String join(String prefix, String path) {
        String joined = ("/" + prefix + "/" + path).replaceAll("/+", "/");
        return joined.length() > 1 && joined.endsWith("/") ? joined.substring(0, joined.length() - 1) : joined;
    }
}
