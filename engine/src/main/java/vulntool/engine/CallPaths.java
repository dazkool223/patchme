package vulntool.engine;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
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
 * Looks for Call paths from the Endpoints of a Spring Boot JAR to Vulnerable methods. The JAR is only read: nothing in
 * it is run or written to disk.
 */
final class CallPaths {
    private static final Comparator<MethodSignature> IN_ORDER = Comparator.comparing(MethodSignature::toString);
    private static final Set<String> RUN_AT_START = Set.of("<init>", "<clinit>");
    private static final Set<String> RUN_AT_START_ANNOTATIONS = Set.of("Bean", "PostConstruct");

    private final JavaView view;
    private final List<Endpoint> endpoints;
    private final Set<ClassType> applicationTypes;
    private final List<MethodSignature> runAtStart;
    private final List<String> unreadable;

    private CallPaths(JavaView view, List<JavaSootClass> application, List<String> unreadable) {
        this.view = view;
        this.unreadable = unreadable;
        this.endpoints = application.stream().flatMap(Endpoint::in)
                .sorted(Comparator.comparing(Endpoint::method, IN_ORDER)).toList();
        // Spring creates them, so there may be no code that does.
        this.applicationTypes = application.stream().filter(c -> !c.isInterface() && !c.isAbstract())
                .map(JavaSootClass::getType).collect(Collectors.toSet());
        this.runAtStart = application.stream().flatMap(c -> c.getMethods().stream())
                .filter(m -> m.isConcrete() && runsAtStart(m)).map(JavaSootMethod::getSignature).sorted(IN_ORDER).toList();
    }

    /** @throws AnalysisException if the JAR is not safe to read */
    static Map<VulnerableMethod, Reachability> find(Path jar, Limits limits, Collection<VulnerableMethod> targets) {
        if (targets.isEmpty()) {
            return Map.of();
        }
        List<String> unreadable = Jar.unreadableLibraries(jar, limits);
        List<FileSystem> open = new ArrayList<>();
        try {
            FileSystem outer = FileSystems.newFileSystem(jar);
            open.add(outer);
            for (String folder : List.of("BOOT-INF", "WEB-INF")) {
                Path classes = outer.getPath("/" + folder + "/classes");
                if (Files.isDirectory(classes)) {
                    return load(classes, open, unreadable).find(targets);
                }
            }
            return all(targets, Reachability.unknown("Not a Spring Boot JAR with classes of its own"));
        } catch (OutOfMemoryError e) {
            return all(targets, Reachability.unknown("Needs more memory than the " + (Runtime.getRuntime().maxMemory() >> 20)
                    + " MB Java may use. Set JDK_JAVA_OPTIONS=-Xmx4g to allow 4 GB"));
        } catch (IOException | RuntimeException | StackOverflowError e) {
            return all(targets, Reachability.unknown("The code could not be analysed: " + e));
        } finally {
            // Libraries before the JAR they are in.
            Collections.reverse(open);
            open.forEach(CallPaths::close);
        }
    }

    private static CallPaths load(Path classes, List<FileSystem> open, List<String> unreadable) throws IOException {
        AnalysisInputLocation application = location(classes);
        List<AnalysisInputLocation> locations = new ArrayList<>(List.of(application));
        for (String folder : List.of("lib", "lib-provided")) {
            Path libraries = classes.resolveSibling(folder);
            if (!Files.isDirectory(libraries)) {
                continue;
            }
            try (DirectoryStream<Path> jars = Files.newDirectoryStream(libraries, "*.jar")) {
                for (Path library : jars) {
                    if (!unreadable.contains(library.getFileName().toString())) {
                        FileSystem inner = FileSystems.newFileSystem(library);
                        open.add(inner);
                        locations.add(location(inner.getPath("/")));
                    }
                }
            }
        }
        // As a library, so that its classes are known but calls inside it are not followed.
        locations.add(new DefaultRuntimeAnalysisInputLocation(SourceType.Library, List.of()));
        JavaView view = new JavaView(locations);
        List<ClassType> types;
        try (Stream<? extends sootup.core.frontend.SootClassSource> sources = application.getClassSources(view)) {
            types = sources.<ClassType>map(source -> source.getClassType()).toList();
        }
        return new CallPaths(view, types.stream().flatMap(type -> view.getClass(type).stream()).toList(), unreadable);
    }

    private static AnalysisInputLocation location(Path root) {
        return PathBasedAnalysisInputLocation.create(root, SourceType.Application, List.of());
    }

    private Map<VulnerableMethod, Reachability> find(Collection<VulnerableMethod> targets) {
        if (endpoints.isEmpty()) {
            return all(targets, Reachability.unknown("No Spring endpoints were found in the application"));
        }
        Map<VulnerableMethod, Reachability> verdicts = new HashMap<>();
        Map<VulnerableMethod, Set<MethodSignature>> wanted = new HashMap<>();
        for (VulnerableMethod target : targets) {
            Set<MethodSignature> methods = signaturesOf(target);
            if (methods.isEmpty()) {
                verdicts.put(target, Reachability.unknown(target.className() + "." + target.name() + " is not in the JAR"));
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
        Map<Endpoint, CallGraph> alone = new HashMap<>();
        wanted.forEach((target, methods) -> verdicts.put(target, verdict(methods, together, alone)));
        return verdicts;
    }

    private Reachability verdict(Set<MethodSignature> target, CallGraph together, Map<Endpoint, CallGraph> alone) {
        for (Endpoint endpoint : endpoints) {
            if (path(together, List.of(endpoint.method()), target).isEmpty()) {
                continue;
            }
            CallGraph own = endpoints.size() == 1 ? together
                    : alone.computeIfAbsent(endpoint, e -> graphFrom(List.of(e.method())));
            List<String> path = path(own, List.of(endpoint.method()), target);
            if (!path.isEmpty()) {
                return Reachability.reachable(endpoint.route(), path);
            }
        }
        List<String> atStart = path(together, runAtStart, target);
        if (!atStart.isEmpty()) {
            return Reachability.unknown(
                    "Called while the application starts, by " + atStart.get(0) + ", so endpoints may use the result");
        }
        if (!unreadable.isEmpty()) {
            return Reachability.unknown(String.join(", ", unreadable) + " could not be read");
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

    /** A shortest path, always the same one, or an empty list. */
    private static List<String> path(CallGraph graph, List<MethodSignature> from, Set<MethodSignature> to) {
        Map<MethodSignature, MethodSignature> callers = new HashMap<>();
        from.forEach(method -> callers.put(method, method));
        Deque<MethodSignature> next = new ArrayDeque<>(from);
        while (!next.isEmpty()) {
            MethodSignature method = next.poll();
            if (to.contains(method)) {
                LinkedList<String> path = new LinkedList<>();
                for (MethodSignature step = method; ; step = callers.get(step)) {
                    path.addFirst(step.getDeclClassType().getFullyQualifiedName() + "." + step.getName());
                    if (step.equals(callers.get(step))) {
                        return path;
                    }
                }
            }
            if (graph.containsMethod(method)) {
                graph.callTargetsFrom(method).stream().sorted(IN_ORDER)
                        .filter(called -> callers.putIfAbsent(called, method) == null).forEach(next::add);
            }
        }
        return List.of();
    }

    private Set<MethodSignature> signaturesOf(VulnerableMethod target) {
        return view.getClass(view.getIdentifierFactory().getClassType(target.className())).stream()
                .flatMap(c -> c.getMethodsByName(target.name()).stream())
                .map(JavaSootMethod::getSignature).collect(Collectors.toSet());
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

    private static Map<VulnerableMethod, Reachability> all(Collection<VulnerableMethod> targets, Reachability verdict) {
        return targets.stream().distinct().collect(Collectors.toMap(target -> target, target -> verdict));
    }

    private static void close(FileSystem files) {
        try {
            files.close();
        } catch (IOException e) {
            // It was only read, so there is nothing to lose.
        }
    }
}
