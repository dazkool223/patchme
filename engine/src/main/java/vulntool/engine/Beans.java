package vulntool.engine;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import sootup.core.types.ClassType;
import sootup.core.types.Type;
import sootup.java.core.JavaSootClass;
import sootup.java.core.JavaSootField;
import sootup.java.core.JavaSootMethod;
import sootup.java.core.views.JavaView;

/**
 * Finds the library classes that Spring creates objects of, although no code that an Endpoint runs does. Only those
 * that can be injected somewhere count, because libraries configure many more than an application uses.
 */
final class Beans {
    private static final Pattern CLASS_NAME = Pattern.compile("L([\\w/$]+)");

    private final JavaView view;
    /** Classes that library configurations create, with everything they extend and implement. */
    private final Map<String, Set<ClassType>> configured = new TreeMap<>();

    private Beans(JavaView view, Set<String> configured) {
        this.view = view;
        for (String name : configured) {
            find(type(name)).filter(Beans::canBeCreated)
                    .ifPresent(c -> this.configured.put(name, supertypes(view, c.getType())));
        }
    }

    /**
     * @param application classes that the application consists of
     * @param configured names of classes that library configurations create
     */
    static Set<ClassType> usedBy(List<JavaSootClass> application, Set<String> configured, JavaView view) {
        return new Beans(view, configured).usedBy(application);
    }

    private Set<ClassType> usedBy(List<JavaSootClass> application) {
        Set<ClassType> created = new HashSet<>();
        Set<ClassType> wanted = new HashSet<>();
        Deque<JavaSootClass> next = new ArrayDeque<>(application);
        while (!next.isEmpty()) {
            for (ClassType type : injectedInto(next.poll())) {
                if (type.getFullyQualifiedName().startsWith("java.") || !wanted.add(type)) {
                    continue;
                }
                Stream<ClassType> matching = configured.entrySet().stream()
                        .filter(bean -> bean.getValue().contains(type)).map(bean -> type(bean.getKey()));
                Stream.concat(Stream.of(type), matching).filter(created::add)
                        .flatMap(bean -> find(bean).stream()).forEach(bean -> {
                            if (canBeCreated(bean)) {
                                next.add(bean);
                            } else {
                                created.remove(bean.getType());
                            }
                        });
            }
        }
        return created;
    }

    private java.util.Optional<JavaSootClass> find(ClassType type) {
        return view.getClass(type);
    }

    private ClassType type(String name) {
        return view.getIdentifierFactory().getClassType(name);
    }

    private static boolean canBeCreated(JavaSootClass type) {
        return !type.isInterface() && !type.isAbstract();
    }

    /** Types of fields, also inside such as List&lt;Handler&gt;, and of what constructors and Bean methods take. */
    private Set<ClassType> injectedInto(JavaSootClass bean) {
        Set<ClassType> types = new HashSet<>();
        for (JavaSootField field : bean.getFields()) {
            add(field.getType(), types);
            field.getGenericSignature().ifPresent(signature -> {
                Matcher name = CLASS_NAME.matcher(signature);
                while (name.find()) {
                    types.add(type(name.group(1).replace('/', '.')));
                }
            });
        }
        for (JavaSootMethod method : bean.getMethods()) {
            if (method.getName().equals("<init>") || CallPaths.isAnnotated(method, Set.of("Bean"))) {
                method.getParameterTypes().forEach(type -> add(type, types));
            }
        }
        return types;
    }

    private static void add(Type type, Set<ClassType> to) {
        if (type instanceof ClassType found) {
            to.add(found);
        }
    }

    /** Of a class or interface, itself included. Those that are in no library here have no supertypes of their own. */
    static Set<ClassType> supertypes(JavaView view, ClassType type) {
        Set<ClassType> found = new java.util.LinkedHashSet<>(List.of(type));
        Deque<ClassType> next = new ArrayDeque<>(found);
        while (!next.isEmpty()) {
            view.getClass(next.poll()).ifPresent(c -> Stream.concat(c.getSuperclass().stream(), c.getInterfaces().stream()
                            .sorted(java.util.Comparator.comparing(ClassType::getFullyQualifiedName)))
                    .filter(found::add).forEach(next::add));
        }
        return found.stream().collect(Collectors.toCollection(java.util.LinkedHashSet::new));
    }
}
