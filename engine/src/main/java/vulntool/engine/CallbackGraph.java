package vulntool.engine;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import sootup.callgraph.MutableCallGraph;
import sootup.callgraph.RapidTypeAnalysisAlgorithm;
import sootup.callgraph.invokedynamic.DynamicInvokeResolver;
import sootup.callgraph.scope.DefaultCallResolver;
import sootup.callgraph.scope.VirtualCallResolver;
import sootup.core.jimple.common.stmt.InvokableStmt;
import sootup.core.model.SootMethod;
import sootup.core.signatures.MethodSignature;
import sootup.core.types.ClassType;
import sootup.java.core.JavaSootMethod;
import sootup.java.core.views.JavaView;

/**
 * A call graph that also has the calls the JDK makes for the code, such as those of a stream or a thread pool. Calls
 * inside the JDK are not followed. Instead, a method that writes a lambda or creates a Runnable counts as calling it.
 */
final class CallbackGraph extends RapidTypeAnalysisAlgorithm {
    private static final Set<String> RUN_BY_THE_JDK = Set.of("java.lang.Runnable", "java.util.concurrent.Callable",
            "java.util.Comparator", "java.lang.reflect.InvocationHandler");

    private final JavaView view;
    private final Jackson jackson;
    private final Map<ClassType, List<MethodSignature>> callbacks = new HashMap<>();

    CallbackGraph(JavaView view, Set<ClassType> created, Jackson jackson) {
        super(view, new HashSet<>(created), new DefaultCallResolver(view), VirtualCallResolver.all(), true,
                DynamicInvokeResolver.bootstrapMethodHandles().withCreationSiteEdges());
        this.view = view;
        this.jackson = jackson;
    }

    @Override
    protected MutableCallGraph initializeCallGraph(List<MethodSignature> entries, List<MethodSignature> initialisers) {
        return new CallStore(Stream.concat(entries.stream(), initialisers.stream()).toList());
    }

    @Override
    protected Stream<MethodSignature> resolveCall(SootMethod caller, InvokableStmt call) {
        Stream<MethodSignature> tree = call.getInvokeExpr()
                .map(invoked -> jackson.treeCall(caller.getSignature(), invoked.getMethodSignature())).orElse(null);
        if (tree != null) {
            return tree;
        }
        Stream<MethodSignature> called = super.resolveCall(caller, call);
        return call.getInvokeExpr().map(sootup.core.jimple.common.expr.AbstractInvokeExpr::getMethodSignature)
                .filter(method -> method.getName().equals("<init>"))
                .map(method -> Stream.concat(called, callbacks.computeIfAbsent(method.getDeclClassType(), this::callbacksOf).stream()))
                .orElse(called);
    }

    private List<MethodSignature> callbacksOf(ClassType created) {
        if (created.getFullyQualifiedName().startsWith("java.")) {
            return List.of();
        }
        List<JavaSootMethod> run = Beans.supertypes(view, created).stream()
                .filter(type -> RUN_BY_THE_JDK.contains(type.getFullyQualifiedName())
                        || type.getFullyQualifiedName().startsWith("java.util.function."))
                .flatMap(type -> view.getClass(type).stream()).flatMap(type -> type.getMethods().stream())
                .filter(JavaSootMethod::isAbstract).toList();
        return view.getClass(created).stream().flatMap(type -> type.getMethods().stream())
                .filter(method -> method.isConcrete() && run.stream().anyMatch(m -> isSame(m, method)))
                .map(JavaSootMethod::getSignature).toList();
    }

    /** With generics, only the name and the number of parameters are the same. */
    static boolean isSame(SootMethod method, SootMethod other) {
        return method.getName().equals(other.getName()) && method.getParameterCount() == other.getParameterCount();
    }
}
