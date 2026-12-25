package vulntool.engine;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import sootup.callgraph.CallGraph;
import sootup.core.inputlocation.AnalysisInputLocation;
import sootup.core.jimple.common.expr.AbstractInvokeExpr;
import sootup.core.jimple.common.expr.JInterfaceInvokeExpr;
import sootup.core.jimple.common.stmt.InvokableStmt;
import sootup.core.jimple.common.stmt.Stmt;
import sootup.core.model.SourceType;
import sootup.core.signatures.MethodSignature;
import sootup.core.types.ClassType;
import sootup.java.bytecode.frontend.inputlocation.DefaultRuntimeAnalysisInputLocation;
import sootup.java.bytecode.frontend.inputlocation.PathBasedAnalysisInputLocation;
import sootup.java.core.HasAnnotation;
import sootup.java.core.JavaSootClass;
import sootup.java.core.JavaSootMethod;
import sootup.java.core.views.JavaView;

/**
 * Looks for Call paths from the Endpoints of an application to Vulnerable methods.
 */
final class CallPaths {
    /** For Endpoints that need their own. Each takes seconds, and up to 20 s was seen. */
    private static final int MOST_GRAPHS = 10;
    private static final Comparator<MethodSignature> IN_ORDER = Comparator.comparing(MethodSignature::toString);
    private static final Set<String> RUN_AT_START = Set.of("<init>", "<clinit>");
    private static final Set<String> RUN_AT_START_ANNOTATIONS = Set.of("Bean", "PostConstruct");
    private static final Set<String> REFLECTION = Set.of("java.lang.reflect.Method.invoke",
            "java.lang.reflect.Constructor.newInstance", "java.lang.Class.newInstance",
            "java.lang.invoke.MethodHandle.invoke", "java.lang.invoke.MethodHandle.invokeExact",
            "java.lang.invoke.MethodHandle.invokeWithArguments");

    private final JavaView view;
    /** Most exposed first, because the first one with a Call path is the one that is reported. */
    private final List<Endpoint> endpoints;
    private final SecurityRules security;
    /** Of the application itself and of the components in libraries, such as its other modules. */
    private final List<JavaSootClass> own;
    private final Set<ClassType> created = new HashSet<>();
    private final List<MethodSignature> runAtStart;
    private final AppCode code;
    private final Jackson jackson;
    /** For all Endpoints. Made when it is first needed. */
    private CallGraph together;

    private CallPaths(JavaView view, List<JavaSootClass> application, AppCode code) {
        this.view = view;
        this.code = code;
        this.jackson = new Jackson(view, code);
        jackson.created().forEach(created::add);
        this.security = SecurityRules.in(code);
        this.own = Stream.concat(application.stream(), code.components().stream()
                .flatMap(name -> view.getClass(view.getIdentifierFactory().getClassType(name)).stream())).toList();
        Stream<Endpoint> functional =
                own.stream().flatMap(c -> c.getMethods().stream()).flatMap(Endpoint::functionalIn);
        this.endpoints = Stream.concat(own.stream().flatMap(c -> Endpoint.in(c, view)), functional)
                .sorted(Comparator.comparing((Endpoint e) -> security.of(e).level())
                        .thenComparing(Endpoint::method, IN_ORDER).thenComparing(Endpoint::route)).toList();
        // Spring creates them, so there may be no code that does.
        own.stream().filter(c -> !c.isInterface() && !c.isAbstract()).map(JavaSootClass::getType).forEach(created::add);
        this.runAtStart = own.stream().flatMap(c -> c.getMethods().stream())
                .filter(m -> m.isConcrete() && runsAtStart(m)).map(JavaSootMethod::getSignature).sorted(IN_ORDER).toList();
    }

    /** A verdict for each set of methods: whether any of them is reached. */
    Map<Set<VulnerableMethod>, Reachability> find(Set<Set<VulnerableMethod>> targets) {
        if (targets.isEmpty()) {
            return Map.of();
        }
        try {
            return search(targets);
        } catch (OutOfMemoryError e) {
            return all(targets, Reachability.unknown("Needs more memory than the " + (Runtime.getRuntime().maxMemory() >> 20)
                    + " MB Java may use. Set JDK_JAVA_OPTIONS=-Xmx4g to allow 4 GB"));
        } catch (RuntimeException | StackOverflowError e) {
            return all(targets, Reachability.unknown("The code could not be analysed: " + e));
        }
    }

    /** Finds the Endpoints. The rest of the code is read when it is needed. */
    static CallPaths load(AppCode code) {
        AnalysisInputLocation application = location(code.classes());
        List<AnalysisInputLocation> locations = new ArrayList<>(List.of(application));
        code.libraries().forEach(library -> locations.add(location(library)));
        // As a library, so that its classes are known but calls inside it are not followed.
        locations.add(new DefaultRuntimeAnalysisInputLocation(SourceType.Library, List.of()));
        JavaView view = new JavaView(locations);
        List<ClassType> types;
        try (Stream<? extends sootup.core.frontend.SootClassSource> sources = application.getClassSources(view)) {
            types = sources.<ClassType>map(source -> source.getClassType()).toList();
        }
        return new CallPaths(view, types.stream().flatMap(type -> view.getClass(type).stream()).toList(), code);
    }

    private static AnalysisInputLocation location(Path root) {
        return PathBasedAnalysisInputLocation.create(root, SourceType.Application, List.of());
    }

    boolean hasEndpoints() {
        return !endpoints.isEmpty();
    }

    private Map<Set<VulnerableMethod>, Reachability> search(Set<Set<VulnerableMethod>> targets) {
        Map<Set<VulnerableMethod>, Reachability> verdicts = new HashMap<>();
        Map<Set<VulnerableMethod>, Set<MethodSignature>> wanted = new HashMap<>();
        for (Set<VulnerableMethod> target : targets) {
            Set<MethodSignature> methods = target.stream().flatMap(this::signaturesOf).collect(Collectors.toSet());
            if (methods.isEmpty()) {
                verdicts.put(target, Reachability.unknown("The vulnerable method is not in the JAR"));
            } else if (methods.stream().noneMatch(jackson::canRun)) {
                verdicts.put(target, Reachability.noPathFound("It only runs for classes that use " + methods.stream()
                        .map(m -> jackson.missingAnnotation(m.getDeclClassType().getFullyQualifiedName(), m.getName()))
                        .distinct().sorted().collect(Collectors.joining(" or ")) + ", and none was found"));
            } else {
                wanted.put(target, methods);
            }
        }
        if (wanted.isEmpty()) {
            return verdicts;
        }
        created.addAll(Beans.usedBy(own, code.configured(), view));
        // One graph for all Endpoints has every path that their own graphs have, and false ones as well: an object that
        // one Endpoint creates seems to be there for the others. So it only shows which Endpoints need their own graph.
        if (together == null) {
            together = graphFrom(endpoints.stream().map(Endpoint::method).toList());
        }
        Set<Set<VulnerableMethod>> unconfirmed = new HashSet<>();
        int graphs = 0;
        for (Endpoint endpoint : endpoints) {
            Reach maybe = reachFrom(together, List.of(endpoint.method()));
            List<Set<VulnerableMethod>> candidates = wanted.keySet().stream()
                    .filter(target -> !verdicts.containsKey(target) && maybe.includes(wanted.get(target))).toList();
            if (candidates.isEmpty()) {
                continue;
            }
            if (graphs == MOST_GRAPHS) {
                unconfirmed.addAll(candidates);
                continue;
            }
            Reach reach = maybe;
            if (endpoints.size() > 1) {
                reach = reachFrom(graphFrom(List.of(endpoint.method())), List.of(endpoint.method()));
                graphs++;
            }
            for (Set<VulnerableMethod> target : candidates) {
                if (reach.includes(wanted.get(target))) {
                    verdicts.put(target, Reachability.reachable(endpoint.route(),
                            security.of(endpoint), reach.pathTo(wanted.get(target))));
                }
            }
        }
        Reach atStart = reachFrom(together, runAtStart);
        wanted.forEach((target, methods) -> {
            if (!verdicts.containsKey(target)) {
                verdicts.put(target, withoutPath(target, methods, atStart, unconfirmed.contains(target)));
            }
        });
        if (verdicts.containsValue(null)) {
            String blocked = blockedBy(together);
            List<MethodSignature> callbacks = blocked == null ? calledByLibraries() : List.of();
            Reach around = reachFrom(callbacks.isEmpty() ? together : graphFrom(callbacks), callbacks);
            verdicts.replaceAll((target, verdict) -> verdict != null ? verdict
                    : blocked != null ? Reachability.unknown(blocked) : withoutPath(wanted.get(target), around));
        }
        return verdicts;
    }

    /** Null if that needs a closer look. */
    private Reachability withoutPath(Set<VulnerableMethod> target, Set<MethodSignature> methods, Reach atStart,
            boolean unconfirmed) {
        if (atStart.includes(methods)) {
            return Reachability.unknown("Called while the application starts, by " + atStart.pathTo(methods).get(0)
                    + ", so endpoints may use the result");
        }
        if (unconfirmed) {
            return Reachability.unknown(
                    "An endpoint may reach it, but only " + MOST_GRAPHS + " endpoints are checked closely");
        }
        if (!code.unreadable().isEmpty()) {
            return Reachability.unknown(String.join(", ", code.unreadable()) + " could not be read");
        }
        if (target.stream().anyMatch(method -> code.isUsedBySpring(method.className()))) {
            return Reachability.unknown(
                    "No endpoint was seen to call it, but Spring uses this library and may call it around the endpoints");
        }
        return null;
    }

    private Reachability withoutPath(Set<MethodSignature> methods, Reach around) {
        if (around.includes(methods)) {
            return Reachability.unknown("Called by " + around.pathTo(methods).get(0)
                    + ", which Spring or another library may run around the endpoints");
        }
        return Reachability.noPathFound("None of the " + endpoints.size()
                + " endpoints was seen to call it. Calls that libraries make through reflection are not followed");
    }

    /** The first thing in the application's own code that hides what an Endpoint runs, or null if there is none. */
    private String blockedBy(CallGraph graph) {
        Reach reach = reachFrom(graph, endpoints.stream().map(Endpoint::method).toList());
        List<JavaSootMethod> methods = own.stream().flatMap(c -> c.getMethods().stream())
                .filter(m -> m.isConcrete() && reach.callers().containsKey(m.getSignature()))
                .sorted(Comparator.comparing(JavaSootMethod::getSignature, IN_ORDER)).toList();
        for (JavaSootMethod method : methods) {
            for (Stmt stmt : method.getBody().getStmts()) {
                if (!(stmt instanceof InvokableStmt call) || call.getInvokeExpr().isEmpty()) {
                    continue;
                }
                AbstractInvokeExpr invoked = call.getInvokeExpr().get();
                MethodSignature called = invoked.getMethodSignature();
                if (REFLECTION.contains(nameOf(called))) {
                    return nameOf(method.getSignature()) + " uses reflection, so what it calls is not known";
                }
                if (invoked instanceof JInterfaceInvokeExpr && isHidden(called) && graph.callsFrom(method.getSignature())
                        .stream().noneMatch(c -> c.invokableStmt().equals(call) && isConcrete(c.targetMethodSignature()))) {
                    return nameOf(method.getSignature()) + " calls " + nameOf(called)
                            + ", and it is not known which code that runs";
                }
            }
        }
        return null;
    }

    /** Not if it is from the JDK, or if Spring provides the code: what Spring uses has its own answer. */
    private boolean isHidden(MethodSignature called) {
        return Beans.supertypes(view, called.getDeclClassType()).stream().noneMatch(type -> {
            String name = type.getFullyQualifiedName();
            return name.startsWith("java.") && !name.equals("java.lang.Object") || name.startsWith("javax.")
                    || name.startsWith("jakarta.") || code.isUsedBySpring(name)
                    || view.getClass(type).stream().anyMatch(CallPaths::hasSpringAnnotation);
        });
    }

    private boolean isConcrete(MethodSignature method) {
        return view.getMethod(method).filter(JavaSootMethod::isConcrete).isPresent();
    }

    /**
     * Methods of the application that code outside it can call: those with an annotation of Spring, and those that
     * override a method of a library. Filters, interceptors, converters and advice are among them.
     */
    private List<MethodSignature> calledByLibraries() {
        Set<MethodSignature> endpointMethods = endpoints.stream().map(Endpoint::method).collect(Collectors.toSet());
        List<MethodSignature> found = new ArrayList<>();
        for (JavaSootClass type : own) {
            List<JavaSootMethod> outside = Beans.supertypes(view, type.getType()).stream()
                    .filter(s -> !s.getFullyQualifiedName().equals("java.lang.Object")
                            && !code.isSameLibrary(s.getFullyQualifiedName(), type.getType().getFullyQualifiedName())
                            || s.getFullyQualifiedName().startsWith("java.") && !s.getFullyQualifiedName().equals("java.lang.Object"))
                    .flatMap(s -> view.getClass(s).stream()).flatMap(c -> c.getMethods().stream())
                    .filter(m -> !m.isStatic() && !m.isPrivate() && !m.getName().startsWith("<")).toList();
            type.getMethods().stream().filter(JavaSootMethod::isConcrete)
                    .filter(m -> hasSpringAnnotation(m) || outside.stream().anyMatch(o -> CallbackGraph.isSame(o, m)))
                    .map(JavaSootMethod::getSignature).filter(m -> !endpointMethods.contains(m)).forEach(found::add);
        }
        return found.stream().sorted(IN_ORDER).toList();
    }

    private static boolean hasSpringAnnotation(HasAnnotation annotated) {
        for (var annotation : annotated.getAnnotations()) {
            if (annotation.getAnnotation().getFullyQualifiedName().startsWith("org.springframework.")) {
                return true;
            }
        }
        return false;
    }

    private static String nameOf(MethodSignature method) {
        return method.getDeclClassType().getFullyQualifiedName() + "." + method.getName();
    }

    /** What runs at the start is in every graph, because an Endpoint can use the objects it creates. */
    private CallGraph graphFrom(List<MethodSignature> methods) {
        List<MethodSignature> entries = Stream.concat(methods.stream(), runAtStart.stream()).distinct().toList();
        return new CallbackGraph(view, created, jackson).initialize(entries);
    }

    private Reach reachFrom(CallGraph graph, List<MethodSignature> start) {
        return Reach.from(graph, start, jackson);
    }

    /** The methods that can be called from some others, nearest first, each with the method that calls it. */
    private record Reach(Map<MethodSignature, MethodSignature> callers) {
        static Reach from(CallGraph graph, List<MethodSignature> start, Jackson jackson) {
            Map<MethodSignature, MethodSignature> callers = new LinkedHashMap<>();
            start.forEach(method -> callers.put(method, method));
            Deque<MethodSignature> next = new ArrayDeque<>(start);
            while (!next.isEmpty()) {
                MethodSignature method = next.poll();
                if (graph.containsMethod(method)) {
                    // Sorted, so that the same JAR always gives the same path.
                    graph.callTargetsFrom(method).stream().sorted(IN_ORDER)
                            .filter(called -> jackson.canRun(called) && callers.putIfAbsent(called, method) == null).forEach(next::add);
                }
            }
            return new Reach(callers);
        }

        boolean includes(Set<MethodSignature> methods) {
            return methods.stream().anyMatch(callers::containsKey);
        }

        /** A shortest path to one of the methods. */
        List<String> pathTo(Set<MethodSignature> methods) {
            LinkedList<String> path = new LinkedList<>();
            MethodSignature step = callers.keySet().stream().filter(methods::contains).findFirst().orElseThrow();
            while (true) {
                path.addFirst(nameOf(step));
                if (step.equals(callers.get(step))) {
                    return path;
                }
                step = callers.get(step);
            }
        }
    }

    private Stream<MethodSignature> signaturesOf(VulnerableMethod target) {
        return view.getClass(view.getIdentifierFactory().getClassType(target.className())).stream()
                .flatMap(c -> c.getMethodsByName(target.name()).stream()).map(JavaSootMethod::getSignature);
    }

    private static boolean runsAtStart(JavaSootMethod method) {
        return RUN_AT_START.contains(method.getName()) || isAnnotated(method, RUN_AT_START_ANNOTATIONS);
    }

    static boolean isAnnotated(JavaSootMethod method, Set<String> annotations) {
        for (var annotation : method.getAnnotations()) {
            if (annotations.contains(annotation.getAnnotation().getClassName())) {
                return true;
            }
        }
        return false;
    }

    private static Map<Set<VulnerableMethod>, Reachability> all(Set<Set<VulnerableMethod>> targets, Reachability verdict) {
        return targets.stream().collect(Collectors.toMap(target -> target, target -> verdict));
    }
}
