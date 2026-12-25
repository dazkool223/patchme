package vulntool.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.signature.SignatureReader;
import org.objectweb.asm.signature.SignatureVisitor;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.MultiANewArrayInsnNode;
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.TypeInsnNode;
import vulntool.engine.ClassPath.Member;
import vulntool.engine.ClassPath.MissingClass;

/**
 * Finds the Breaking changes: where the application's own code no longer fits the libraries. An upgrade means that the
 * application is built again, so a change counts if the code would not compile, not if only the old class files fail.
 *
 * <p>Not done with japicmp, which was looked at in Dec 2026: it lists every change between two libraries, but not which
 * of them an application uses, and it needs Javassist, Guava and JAXB.
 */
final class BrokenCode {
    private static final String LAMBDAS = "java/lang/invoke/LambdaMetafactory";
    private static final int MOST_REPLACEMENTS = 5;

    /** Where the application uses something. */
    private record Place(ClassNode type, MethodNode method, AbstractInsnNode instruction, Integer line) {
    }

    /** What is told apart in the report. The same call twice in a method is one Breaking change. */
    private record Key(String className, String method, String change, String before, List<String> after) {
    }

    private final ClassPath before;
    private final ClassPath after;
    private final Set<String> upgraded;
    private final Set<String> latest;
    private final Map<Key, BreakingChange> found = new LinkedHashMap<>();
    private final Set<String> missing = new TreeSet<>();

    /**
     * @param before the class path in use
     * @param after the one with the upgraded libraries
     * @param upgraded names of the classes in the old versions of those libraries, with slashes
     * @param latest names of the classes in their new versions
     */
    BrokenCode(ClassPath before, ClassPath after, Set<String> upgraded, Set<String> latest) {
        this.before = before;
        this.after = after;
        this.upgraded = upgraded;
        this.latest = latest;
    }

    void check(ClassNode type) {
        Place whole = new Place(type, null, null, null);
        checkType(whole, type.superName);
        type.interfaces.forEach(name -> checkType(whole, name));
        checkSignature(whole, type.signature);
        checkAnnotations(whole, type.visibleAnnotations, type.invisibleAnnotations);
        for (FieldNode field : type.fields) {
            checkType(whole, Type.getType(field.desc));
            checkSignature(whole, field.signature);
            checkAnnotations(whole, field.visibleAnnotations, field.invisibleAnnotations);
        }
        ifKnown(() -> checkWhatItExtends(type));
        type.methods.forEach(method -> check(type, method));
    }

    List<BreakingChange> changes() {
        return found.values().stream().sorted(Comparator.comparing(BreakingChange::className)
                .thenComparing(BreakingChange::line, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(BreakingChange::method, Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(BreakingChange::change)
                .thenComparing(BreakingChange::before, Comparator.nullsFirst(Comparator.naturalOrder()))).toList();
    }

    /** Classes that the new versions need and that are nowhere to be found. */
    Set<String> missing() {
        return missing;
    }

    private void check(ClassNode type, MethodNode method) {
        Place start = new Place(type, method, null, firstLine(method));
        for (Type parameter : Type.getArgumentTypes(method.desc)) {
            checkType(start, parameter);
        }
        checkType(start, Type.getReturnType(method.desc));
        checkSignature(start, method.signature);
        checkAnnotations(start, method.visibleAnnotations, method.invisibleAnnotations);
        method.exceptions.forEach(name -> checkType(start, name));
        for (TryCatchBlockNode block : method.tryCatchBlocks) {
            checkType(start, block.type);
        }
        Integer line = null;
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof LineNumberNode number) {
                line = number.line;
            }
            Place place = new Place(type, method, instruction, line);
            ifKnown(() -> check(place, instruction));
        }
    }

    private void check(Place place, AbstractInsnNode instruction) {
        if (instruction instanceof MethodInsnNode call) {
            checkMethod(place, call.owner, call.name, call.desc);
        } else if (instruction instanceof FieldInsnNode use) {
            checkField(place, use);
        } else if (instruction instanceof TypeInsnNode use) {
            checkType(place, Type.getObjectType(use.desc));
            if (use.getOpcode() == Opcodes.NEW && upgraded.contains(use.desc)) {
                checkCreation(place, use.desc);
            }
        } else if (instruction instanceof LdcInsnNode constant && constant.cst instanceof Type type) {
            checkType(place, type);
        } else if (instruction instanceof MultiANewArrayInsnNode array) {
            checkType(place, Type.getType(array.desc));
        } else if (instruction instanceof InvokeDynamicInsnNode dynamic) {
            for (Object argument : dynamic.bsmArgs) {
                if (argument instanceof Handle handle && handle.getDesc().startsWith("(")) {
                    checkMethod(place, handle.getOwner(), handle.getName(), handle.getDesc());
                }
            }
            if (dynamic.bsm.getOwner().equals(LAMBDAS)) {
                checkLambda(place, Type.getReturnType(dynamic.desc).getInternalName());
            }
        }
    }

    private void checkType(Place place, Type type) {
        if (type.getSort() == Type.ARRAY) {
            checkType(place, type.getElementType());
        } else if (type.getSort() == Type.OBJECT) {
            checkType(place, type.getInternalName());
        }
    }

    /** @param name with slashes, or null */
    private void checkType(Place place, String name) {
        ClassNode old = name == null || !upgraded.contains(name) ? null : before.find(name);
        if (old == null) {
            return;
        }
        ClassNode now = after.find(name);
        if (now == null) {
            String simpleName = name.substring(name.lastIndexOf('/'));
            report(place, "Class removed", ClassPath.dotted(name), latest.stream().filter(n -> n.endsWith(simpleName))
                    .sorted().limit(MOST_REPLACEMENTS).map(ClassPath::dotted).toList());
        } else if (isPublic(old) && !isPublic(now)) {
            report(place, "No longer accessible", ClassPath.describe(old), List.of(ClassPath.describe(now)));
        }
    }

    private void checkSignature(Place place, String signature) {
        if (signature != null) {
            new SignatureReader(signature).accept(new SignatureVisitor(Opcodes.ASM9) {
                private String current;

                @Override
                public void visitClassType(String name) {
                    current = name;
                    checkType(place, name);
                }

                @Override
                public void visitInnerClassType(String name) {
                    current += "$" + name;
                    checkType(place, current);
                }
            });
        }
    }

    private void checkAnnotations(Place place, List<AnnotationNode> visible, List<AnnotationNode> invisible) {
        for (List<AnnotationNode> annotations : java.util.Arrays.asList(visible, invisible)) {
            for (AnnotationNode annotation : annotations == null ? List.<AnnotationNode>of() : annotations) {
                String name = Type.getType(annotation.desc).getInternalName();
                checkType(place, name);
                ClassNode old = upgraded.contains(name) ? before.find(name) : null;
                if (old == null || after.find(name) == null || annotation.values == null) {
                    continue;
                }
                for (int i = 0; i < annotation.values.size(); i += 2) {
                    String element = (String) annotation.values.get(i);
                    ifKnown(() -> {
                        if (after.methods(name, element).isEmpty()) {
                            before.methods(name, element).stream().findFirst()
                                    .ifPresent(m -> report(place, "Method removed", m.toString(), List.of()));
                        }
                    });
                }
            }
        }
    }

    private void checkCreation(Place place, String name) {
        ClassNode old = before.find(name);
        ClassNode now = after.find(name);
        if (old != null && now != null && (old.access & Opcodes.ACC_ABSTRACT) == 0 && (now.access & Opcodes.ACC_ABSTRACT) != 0) {
            report(place, "Now abstract", ClassPath.describe(old), List.of(ClassPath.describe(now)));
        }
    }

    private void checkMethod(Place place, String owner, String name, String type) {
        if (owner.startsWith("[")) {
            return;
        }
        checkType(place, owner);
        if (!isTouched(owner) || after.find(owner) == null) {
            return;
        }
        Member old = before.method(owner, name, type);
        if (old == null) {
            return;
        }
        Member now = after.method(owner, name, type);
        if (now == null) {
            List<Member> others = after.methods(owner, name).stream()
                    .filter(m -> !m.is(Opcodes.ACC_SYNTHETIC) && m.isAccessibleFrom(place.type().name, after)).toList();
            now = others.stream().filter(m -> stillCompiles(place, old, m)).findFirst().orElse(null);
            if (now == null) {
                report(place, others.isEmpty() ? "Method removed" : "Signature changed", old.toString(),
                        others.stream().map(Member::toString).distinct().limit(MOST_REPLACEMENTS).toList());
                return;
            }
        }
        checkUse(place, old, now);
        if (place.instruction() instanceof MethodInsnNode && now.thrown().stream().anyMatch(e -> isNewAndUnhandled(place, old, e))) {
            report(place, "Throws a new checked exception", old.toString(), List.of(now.toString()));
        }
    }

    private void checkField(Place place, FieldInsnNode use) {
        checkType(place, use.owner);
        if (!isTouched(use.owner) || after.find(use.owner) == null) {
            return;
        }
        Member old = before.field(use.owner, use.name);
        if (old == null) {
            return;
        }
        Member now = after.field(use.owner, use.name);
        boolean isWritten = use.getOpcode() == Opcodes.PUTFIELD || use.getOpcode() == Opcodes.PUTSTATIC;
        if (now == null) {
            report(place, "Field removed", old.toString(), List.of());
        } else if (isWritten ? !after.fits(Type.getType(old.type()), Type.getType(now.type()))
                : !after.fits(Type.getType(now.type()), Type.getType(old.type()))) {
            report(place, "Type changed", old.toString(), List.of(now.toString()));
        } else if (isWritten && now.is(Opcodes.ACC_FINAL) && !old.is(Opcodes.ACC_FINAL)) {
            report(place, "Now final", old.toString(), List.of(now.toString()));
        } else {
            checkUse(place, old, now);
        }
    }

    private void checkUse(Place place, Member old, Member now) {
        if (!now.isAccessibleFrom(place.type().name, after)) {
            report(place, "No longer accessible", old.toString(), List.of(now.toString()));
        } else if (old.is(Opcodes.ACC_STATIC) && !now.is(Opcodes.ACC_STATIC)) {
            report(place, "No longer static", old.toString(), List.of(now.toString()));
        }
    }

    /** Whether code that calls the old method also fits the new one, if it is compiled again. */
    private boolean stillCompiles(Place place, Member old, Member now) {
        return takes(now, Type.getArgumentTypes(old.type()))
                && (hasFittingResult(old, now) || isResultOnlyUsedAs(place, old, Type.getReturnType(now.type())));
    }

    private boolean hasFittingResult(Member old, Member now) {
        Type result = Type.getReturnType(old.type());
        return result.getSort() == Type.VOID || after.fits(Type.getReturnType(now.type()), result);
    }

    /** Whether the result is ignored, or only used to call a method that the new type of the result has as well. */
    private boolean isResultOnlyUsedAs(Place place, Member old, Type now) {
        if (!(place.instruction() instanceof MethodInsnNode)) {
            return false;
        }
        AbstractInsnNode next = place.instruction().getNext();
        while (next != null && next.getOpcode() < 0) {
            next = next.getNext();
        }
        if (next == null || next.getOpcode() == Opcodes.POP || next.getOpcode() == Opcodes.POP2) {
            return next != null;
        }
        Type result = Type.getReturnType(old.type());
        // With arguments, another value would be on top of the result, so this only looks at methods without.
        if (now.getSort() != Type.OBJECT || result.getSort() != Type.OBJECT || !(next instanceof MethodInsnNode call)
                || !call.owner.equals(result.getInternalName()) || !call.desc.startsWith("()")
                || call.getOpcode() == Opcodes.INVOKESTATIC) {
            return false;
        }
        Member used = before.method(call.owner, call.name, call.desc);
        return used != null && after.methods(now.getInternalName(), call.name).stream().anyMatch(
                m -> m.isAccessibleFrom(place.type().name, after) && m.parameterCount() == 0 && hasFittingResult(used, m));
    }

    private boolean takes(Member method, Type[] values) {
        Type[] asked = Type.getArgumentTypes(method.type());
        if (asked.length == values.length && fit(values, asked, values.length)) {
            return true;
        }
        if (!method.is(Opcodes.ACC_VARARGS) || values.length < asked.length - 1 || !fit(values, asked, asked.length - 1)) {
            return false;
        }
        Type rest = Type.getType(asked[asked.length - 1].getDescriptor().substring(1));
        for (int i = asked.length - 1; i < values.length; i++) {
            if (!after.fits(values[i], rest)) {
                return false;
            }
        }
        return true;
    }

    private boolean fit(Type[] values, Type[] asked, int count) {
        for (int i = 0; i < count; i++) {
            if (!after.fits(values[i], asked[i])) {
                return false;
            }
        }
        return true;
    }

    private boolean isNewAndUnhandled(Place place, Member old, String exception) {
        if (after.isA(exception, "java/lang/RuntimeException") || after.isA(exception, "java/lang/Error")
                || old.thrown().stream().anyMatch(e -> after.isA(exception, e))
                || place.method().exceptions.stream().anyMatch(e -> after.isA(exception, e))) {
            return false;
        }
        int at = place.method().instructions.indexOf(place.instruction());
        return place.method().tryCatchBlocks.stream().noneMatch(block -> block.type != null
                && place.method().instructions.indexOf(block.start) <= at
                && at < place.method().instructions.indexOf(block.end) && after.isA(exception, block.type));
    }

    /** A lambda or a method reference has to fit the one method of its interface. */
    private void checkLambda(Place place, String type) {
        if (!isTouched(type) || after.find(type) == null) {
            return;
        }
        List<Member> old = before.toImplement(type);
        List<Member> now = after.toImplement(type);
        if (old.size() != 1) {
            return;
        }
        List<String> signatures = now.stream().map(Member::toString).toList();
        if (now.size() != 1) {
            report(place, "No longer fits a lambda", old.get(0).toString(), signatures);
            return;
        }
        Type oldResult = Type.getReturnType(old.get(0).type());
        Type newResult = Type.getReturnType(now.get(0).type());
        if (!List.of(Type.getArgumentTypes(old.get(0).type())).equals(List.of(Type.getArgumentTypes(now.get(0).type())))
                || newResult.getSort() != Type.VOID && !after.fits(oldResult, newResult)) {
            report(place, "Signature changed", old.get(0).toString(), signatures);
        }
    }

    private void checkWhatItExtends(ClassNode type) {
        if (!isTouched(type.name)) {
            return;
        }
        Place whole = new Place(type, null, null, null);
        List<String> parents = new ArrayList<>(type.interfaces);
        parents.add(type.superName);
        for (String name : parents) {
            ClassNode old = before.find(name);
            ClassNode now = after.find(name);
            if (old == null || now == null) {
                // Reported as a class that was removed.
                return;
            }
            if (((old.access ^ now.access) & Opcodes.ACC_INTERFACE) != 0) {
                report(whole, "Changed between class and interface", ClassPath.describe(old), List.of(ClassPath.describe(now)));
                return;
            }
            if ((old.access & Opcodes.ACC_FINAL) == 0 && (now.access & Opcodes.ACC_FINAL) != 0) {
                report(whole, "Now final", ClassPath.describe(old), List.of(ClassPath.describe(now)));
            }
        }
        Set<String> reported = new HashSet<>();
        for (MethodNode method : type.methods) {
            if (!method.name.startsWith("<") && (method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0
                    && checkOverride(type, method)) {
                reported.add(method.name);
            }
        }
        if ((type.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE)) == 0) {
            List<Member> known = before.lineage(type.name).stream()
                    .flatMap(c -> c.methods.stream().map(m -> before.method(c.name, m.name, m.desc))).toList();
            after.toImplement(type.name).stream()
                    .filter(m -> !reported.contains(m.name()) && known.stream().noneMatch(k -> isSame(k, m)))
                    // With generics, its types can differ from those of the method that implements it.
                    .filter(m -> after.methods(type.name, m.name()).stream().noneMatch(
                            o -> !o.is(Opcodes.ACC_ABSTRACT) && o.parameterCount() == m.parameterCount()))
                    .forEach(m -> report(whole, "New method to implement", null, List.of(m.toString())));
        }
    }

    private static boolean isSame(Member method, Member other) {
        return method.name().equals(other.name()) && method.type().equals(other.type());
    }

    /** @return whether something was reported */
    private boolean checkOverride(ClassNode type, MethodNode method) {
        Member old = overridden(before, type, method).stream().filter(m -> m.type().equals(method.desc)).findFirst().orElse(null);
        if (old == null) {
            return false;
        }
        Place place = new Place(type, method, null, firstLine(method));
        List<Member> now = overridden(after, type, method);
        Member same = now.stream().filter(m -> m.type().equals(method.desc)).findFirst().orElse(null);
        if (same == null) {
            Type[] parameters = Type.getArgumentTypes(method.desc);
            Type result = Type.getReturnType(method.desc);
            boolean fits = now.stream().anyMatch(m -> m.parameterCount() == parameters.length
                    && ((method.access & Opcodes.ACC_SYNTHETIC) != 0
                            || List.of(parameters).equals(List.of(Type.getArgumentTypes(m.type())))
                                    && after.fits(result, Type.getReturnType(m.type()))));
            if (!fits) {
                report(place, now.isEmpty() ? "Overridden method removed" : "Signature changed", old.toString(),
                        now.stream().map(Member::toString).distinct().limit(MOST_REPLACEMENTS).toList());
            }
            return !fits;
        }
        if (same.is(Opcodes.ACC_FINAL) && !old.is(Opcodes.ACC_FINAL)) {
            report(place, "Now final", old.toString(), List.of(same.toString()));
            return true;
        }
        return false;
    }

    /** Methods with the same name in what a class extends. */
    private static List<Member> overridden(ClassPath classes, ClassNode type, MethodNode method) {
        return classes.methods(type.name, method.name).stream()
                .filter(m -> !m.owner().name.equals(type.name) && !m.is(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC)).toList();
    }

    /** Whether a class is from an upgraded library or extends one that is. */
    private boolean isTouched(String name) {
        if (upgraded.contains(name)) {
            return true;
        }
        try {
            return before.lineage(name).stream().anyMatch(type -> upgraded.contains(type.name));
        } catch (MissingClass e) {
            // The application runs without it, for example because it is optional.
            return false;
        }
    }

    private void ifKnown(Runnable check) {
        try {
            check.run();
        } catch (MissingClass e) {
            if (before.find(e.getMessage().replace('.', '/')) == null) {
                missing.add(e.getMessage());
            }
        }
    }

    private void report(Place place, String change, String old, List<String> now) {
        String className = ClassPath.dotted(place.type().name);
        String method = place.method() == null ? null : nameOf(place.method());
        found.putIfAbsent(new Key(className, method, change, old, now),
                new BreakingChange(change, className, method, place.line(), old, now));
    }

    /** The compiler moves the code of a lambda to a method of its own. */
    private static String nameOf(MethodNode method) {
        String[] parts = method.name.split("\\$");
        return parts.length > 2 && parts[0].equals("lambda") ? parts[1].equals("new") ? "<init>" : parts[1] : method.name;
    }

    private static Integer firstLine(MethodNode method) {
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof LineNumberNode number) {
                return number.line;
            }
        }
        return null;
    }

    private static boolean isPublic(ClassNode type) {
        return (type.access & Opcodes.ACC_PUBLIC) != 0;
    }
}
