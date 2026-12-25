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
 * @param route such as GET /orders/{id}, or ANY if the method is not limited. The first if there are several
 * @param verbs empty if the method is not limited or not known
 * @param paths empty if they are not known
 * @param hasSecurityAnnotation whether an annotation says who may use it
 */
record Endpoint(String route, MethodSignature method, List<String> verbs, List<String> paths,
        boolean hasSecurityAnnotation) {
    private static final Set<String> SECURITY_ANNOTATIONS =
            Set.of("PreAuthorize", "PostAuthorize", "Secured", "RolesAllowed", "DenyAll");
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
        List<String> prefixes = types.stream().flatMap(Endpoint::mapping).map(Endpoint::pathsOf).findFirst()
                .orElse(List.of(""));
        boolean isGuarded = types.stream().anyMatch(type -> hasSecurityAnnotation(type, view));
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
                List<JavaSootMethod> declarations = Stream.concat(Stream.of(method), types.stream()
                        .flatMap(t -> t.getMethods().stream()).filter(m -> CallbackGraph.isSame(m, method))).toList();
                declarations.stream().flatMap(Endpoint::mapping).findFirst().ifPresent(mapping -> {
                    List<String> verbs = verbsOf(mapping);
                    List<String> paths = prefixes.stream()
                            .flatMap(prefix -> pathsOf(mapping).stream().map(path -> join(prefix, path))).toList();
                    endpoints.add(new Endpoint((verbs.isEmpty() ? "ANY" : verbs.get(0)) + " " + paths.get(0),
                            method.getSignature(), verbs, paths,
                            isGuarded || declarations.stream().anyMatch(m -> hasSecurityAnnotation(m, view))));
                });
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
                        + (target.method().getName().startsWith("lambda$") ? method.getName() : target.method().getName()), target.method(), List.of(), List.of(), false));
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

    /** Also if it is on an annotation that the application made itself. */
    private static boolean hasSecurityAnnotation(HasAnnotation annotated, JavaView view) {
        for (AnnotationUsage annotation : annotated.getAnnotations()) {
            if (SECURITY_ANNOTATIONS.contains(annotation.getAnnotation().getClassName())) {
                return true;
            }
            for (JavaSootClass type : view.getClass(annotation.getAnnotation()).stream().toList()) {
                for (AnnotationUsage inherited : type.getAnnotations()) {
                    if (SECURITY_ANNOTATIONS.contains(inherited.getAnnotation().getClassName())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static List<String> verbsOf(AnnotationUsage mapping) {
        String name = mapping.getAnnotation().getClassName();
        if (!name.equals("RequestMapping")) {
            return List.of(name.replace("Mapping", "").toUpperCase(Locale.ROOT));
        }
        return all(mapping.getValues(), "method").filter(EnumConstant.class::isInstance)
                .map(verb -> ((EnumConstant) verb).getValue()).toList();
    }

    private static List<String> pathsOf(AnnotationUsage mapping) {
        List<String> paths = Stream.concat(all(mapping.getValues(), "value"), all(mapping.getValues(), "path"))
                .filter(StringConstant.class::isInstance).map(path -> ((StringConstant) path).getValue()).toList();
        return paths.isEmpty() ? List.of("") : paths;
    }

    /** A list, or one value where the source left out the braces. */
    private static Stream<?> all(Map<String, Object> values, String name) {
        Object value = values.get(name);
        return value instanceof List<?> list ? list.stream() : Stream.ofNullable(value);
    }

    private static String join(String prefix, String path) {
        String joined = ("/" + prefix + "/" + path).replaceAll("/+", "/");
        return joined.length() > 1 && joined.endsWith("/") ? joined.substring(0, joined.length() - 1) : joined;
    }
}
