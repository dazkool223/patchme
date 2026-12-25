package vulntool.engine;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import sootup.core.jimple.common.constant.EnumConstant;
import sootup.core.jimple.common.constant.StringConstant;
import sootup.core.signatures.MethodSignature;
import sootup.java.core.AnnotationUsage;
import sootup.java.core.HasAnnotation;
import sootup.java.core.JavaSootClass;
import sootup.java.core.JavaSootMethod;

/**
 * An HTTP route that the application handles.
 *
 * @param route such as GET /orders/{id}, or ANY if the method is not limited
 */
record Endpoint(String route, MethodSignature method) {
    private static final String PACKAGE = "org.springframework.web.bind.annotation.";
    private static final List<String> MAPPINGS = List.of(
            "GetMapping", "PostMapping", "PutMapping", "DeleteMapping", "PatchMapping", "RequestMapping");

    static Stream<Endpoint> in(JavaSootClass controller) {
        if (controller.isInterface()) {
            return Stream.empty();
        }
        String prefix = mapping(controller).map(Endpoint::pathOf).findFirst().orElse("");
        return controller.getMethods().stream().filter(JavaSootMethod::isConcrete)
                .flatMap(method -> mapping(method).limit(1).map(mapping -> new Endpoint(
                        verbOf(mapping) + " " + join(prefix, pathOf(mapping)), method.getSignature())));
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
