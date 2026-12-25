package vulntool.engine;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import sootup.callgraph.CallGraph;
import sootup.callgraph.CallGraphDifference;
import sootup.callgraph.CallSequenceComparator;
import sootup.callgraph.MutableCallGraph;
import sootup.core.jimple.common.stmt.InvokableStmt;
import sootup.core.signatures.MethodSignature;

/**
 * Keeps the calls of a call graph. SootUp has a class for this as well, but that needs Graph4J, which has the GPL as its
 * licence and so cannot be part of our JAR.
 */
final class CallStore implements MutableCallGraph {
    private final List<MethodSignature> entries;
    /** By the method that calls. Has every method, also those that call nothing. */
    private final Map<MethodSignature, Set<Call>> from = new HashMap<>();
    private final Map<MethodSignature, Set<Call>> to = new HashMap<>();

    CallStore(List<MethodSignature> entries) {
        this.entries = List.copyOf(entries);
    }

    @Override
    public void addMethod(MethodSignature method) {
        from.computeIfAbsent(method, m -> new HashSet<>());
        to.computeIfAbsent(method, m -> new HashSet<>());
    }

    @Override
    public void addCall(MethodSignature source, MethodSignature target, InvokableStmt stmt) {
        addCall(new Call(source, target, stmt));
    }

    @Override
    public void addCall(Call call) {
        addCallIfAbsent(call);
    }

    @Override
    public boolean addCallIfAbsent(Call call) {
        addMethod(call.sourceMethodSignature());
        addMethod(call.targetMethodSignature());
        return from.get(call.sourceMethodSignature()).add(call) && to.get(call.targetMethodSignature()).add(call);
    }

    @Override
    public Set<MethodSignature> getMethodSignatures() {
        return Set.copyOf(from.keySet());
    }

    @Override
    public Set<Call> getCalls() {
        return from.values().stream().flatMap(Collection::stream).collect(Collectors.toSet());
    }

    @Override
    public Set<MethodSignature> callTargetsFrom(MethodSignature method) {
        return methods(callsFrom(method), Call::targetMethodSignature);
    }

    @Override
    public Set<MethodSignature> callSourcesTo(MethodSignature method) {
        return methods(callsTo(method), Call::sourceMethodSignature);
    }

    private static Set<MethodSignature> methods(Set<Call> calls, Function<Call, MethodSignature> side) {
        return calls.stream().map(side).collect(Collectors.toSet());
    }

    @Override
    public Set<Call> callsFrom(MethodSignature method) {
        return known(from, method);
    }

    @Override
    public Set<Call> sortedCallsFrom(MethodSignature method) {
        List<Call> calls = new ArrayList<>(callsFrom(method));
        calls.sort(new CallSequenceComparator());
        return new LinkedHashSet<>(calls);
    }

    @Override
    public Set<Call> callsTo(MethodSignature method) {
        return known(to, method);
    }

    /** A copy, because SootUp can add calls while it goes through them. */
    private static Set<Call> known(Map<MethodSignature, Set<Call>> calls, MethodSignature method) {
        Set<Call> found = calls.get(method);
        if (found == null) {
            throw new IllegalArgumentException("Not in the call graph: " + method);
        }
        return new HashSet<>(found);
    }

    @Override
    public boolean containsMethod(MethodSignature method) {
        return from.containsKey(method);
    }

    /** Also if the call is an implicit one, such as that of a static initialiser. */
    @Override
    public boolean containsCall(MethodSignature source, MethodSignature target, InvokableStmt stmt) {
        return containsMethod(source) && from.get(source).stream()
                .anyMatch(c -> c.targetMethodSignature().equals(target) && c.invokableStmt().equals(stmt));
    }

    @Override
    public boolean containsCall(Call call) {
        return containsMethod(call.sourceMethodSignature()) && from.get(call.sourceMethodSignature()).contains(call);
    }

    @Override
    public int callCount() {
        return from.values().stream().mapToInt(Set::size).sum();
    }

    @Override
    public MutableCallGraph copy() {
        CallStore copy = new CallStore(entries);
        from.keySet().forEach(copy::addMethod);
        getCalls().forEach(copy::addCall);
        return copy;
    }

    @Override
    public List<MethodSignature> getEntryMethods() {
        return entries;
    }

    @Override
    public CallGraphDifference diff(CallGraph other) {
        return new CallGraphDifference(this, other);
    }
}
