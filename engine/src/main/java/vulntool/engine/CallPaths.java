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
import sootup.callgraph.RapidTypeAnalysisAlgorithm;
import sootup.callgraph.scope.DefaultCallResolver;
import sootup.callgraph.scope.VirtualCallResolver;
import sootup.core.inputlocation.AnalysisInputLocation;
import sootup.core.model.SourceType;
import sootup.core.signatures.MethodSignature;
import sootup.core.types.ClassType;
import sootup.java.bytecode.frontend.inputlocation.DefaultRuntimeAnalysisInputLocation;
import sootup.java.bytecode.frontend.inputlocation.PathBasedAnalysisInputLocation;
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

    private final JavaView view;
    private final List<Endpoint> endpoints;
    private final Set<ClassType> applicationTypes;
    private final List<MethodSignature> runAtStart;
    private final AppCode code;

    private CallPaths(JavaView view, List<JavaSootClass> application, AppCode code) {
        this.view = view;
        this.code = code;
        this.endpoints = application.stream().flatMap(Endpoint::in)
                .sorted(Comparator.comparing(Endpoint::method, IN_ORDER)).toList();
        // Spring creates them, so there may be no code that does.
        this.applicationTypes = application.stream().filter(c -> !c.isInterface() && !c.isAbstract())
                .map(JavaSootClass::getType).collect(Collectors.toSet());
        this.runAtStart = application.stream().flatMap(c -> c.getMethods().stream())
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
            } else {
                wanted.put(target, methods);
            }
        }
        if (wanted.isEmpty()) {
            return verdicts;
        }
        // One graph for all Endpoints has every path that their own graphs have, and false ones as well: an object that
        // one Endpoint creates seems to be there for the others. So it only shows which Endpoints need their own graph.
        CallGraph together = graphFrom(endpoints.stream().map(Endpoint::method).toList());
        Set<Set<VulnerableMethod>> unconfirmed = new HashSet<>();
        int graphs = 0;
        for (Endpoint endpoint : endpoints) {
            Reach maybe = Reach.from(together, List.of(endpoint.method()));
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
                reach = Reach.from(graphFrom(List.of(endpoint.method())), List.of(endpoint.method()));
                graphs++;
            }
            for (Set<VulnerableMethod> target : candidates) {
                if (reach.includes(wanted.get(target))) {
                    verdicts.put(target, Reachability.reachable(endpoint.route(), reach.pathTo(wanted.get(target))));
                }
            }
        }
        Reach atStart = Reach.from(together, runAtStart);
        wanted.forEach((target, methods) -> verdicts.computeIfAbsent(
                target, key -> withoutPath(key, methods, atStart, unconfirmed.contains(key))));
        return verdicts;
    }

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
        return Reachability.noPathFound("None of the " + endpoints.size()
                + " endpoints was seen to call it. Calls made through reflection are not followed");
    }

    /** What runs at the start is in every graph, because an Endpoint can use the objects it creates. */
    private CallGraph graphFrom(List<MethodSignature> methods) {
        List<MethodSignature> entries = Stream.concat(methods.stream(), runAtStart.stream()).distinct().toList();
        return new RapidTypeAnalysisAlgorithm(view, new HashSet<>(applicationTypes), new DefaultCallResolver(view),
                VirtualCallResolver.all(), true).initialize(entries);
    }

    /** The methods that can be called from some others, nearest first, each with the method that calls it. */
    private record Reach(Map<MethodSignature, MethodSignature> callers) {
        static Reach from(CallGraph graph, List<MethodSignature> start) {
            Map<MethodSignature, MethodSignature> callers = new LinkedHashMap<>();
            start.forEach(method -> callers.put(method, method));
            Deque<MethodSignature> next = new ArrayDeque<>(start);
            while (!next.isEmpty()) {
                MethodSignature method = next.poll();
                if (graph.containsMethod(method)) {
                    // Sorted, so that the same JAR always gives the same path.
                    graph.callTargetsFrom(method).stream().sorted(IN_ORDER)
                            .filter(called -> callers.putIfAbsent(called, method) == null).forEach(next::add);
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
                path.addFirst(step.getDeclClassType().getFullyQualifiedName() + "." + step.getName());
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
        if (RUN_AT_START.contains(method.getName())) {
            return true;
        }
        for (var annotation : method.getAnnotations()) {
            if (RUN_AT_START_ANNOTATIONS.contains(annotation.getAnnotation().getClassName())) {
                return true;
            }
        }
        return false;
    }

    private static Map<Set<VulnerableMethod>, Reachability> all(Set<Set<VulnerableMethod>> targets, Reachability verdict) {
        return targets.stream().collect(Collectors.toMap(target -> target, target -> verdict));
    }
}
