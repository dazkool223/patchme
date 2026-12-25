package vulntool.engine;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * The classes that code can use, without the code in them. Names have slashes. For one thread.
 */
final class ClassPath {
    private static final String OBJECT = "java/lang/Object";
    private static final List<Integer> NUMBERS =
            List.of(Type.BYTE, Type.SHORT, Type.INT, Type.LONG, Type.FLOAT, Type.DOUBLE);

    /** A field or method with the class it is in. The parts of a method that a field does not have are empty. */
    record Member(ClassNode owner, int access, String name, String type, List<String> thrown) {
        private Member(ClassNode owner, MethodNode method) {
            this(owner, method.access, method.name, method.desc, method.exceptions == null ? List.of() : method.exceptions);
        }

        private Member(ClassNode owner, FieldNode field) {
            this(owner, field.access, field.name, field.desc, List.of());
        }

        boolean is(int flag) {
            return (access & flag) != 0;
        }

        /** For methods. */
        int parameterCount() {
            return Type.getArgumentTypes(type).length;
        }

        boolean isAccessibleFrom(String className, ClassPath classes) {
            return is(Opcodes.ACC_PUBLIC) || owner.name.equals(className)
                    || !is(Opcodes.ACC_PRIVATE) && packageOf(owner.name).equals(packageOf(className))
                    || is(Opcodes.ACC_PROTECTED) && classes.isA(className, owner.name);
        }

        /** Like in source code, but with whole class names. */
        @Override
        public String toString() {
            StringBuilder text = new StringBuilder(wordsFor(access));
            if (!type.startsWith("(")) {
                return text.append(Type.getType(type).getClassName()).append(' ').append(dotted(owner.name)).append('.')
                        .append(name).toString();
            }
            if (!name.equals("<init>")) {
                text.append(Type.getReturnType(type).getClassName()).append(' ');
            }
            text.append(dotted(owner.name)).append(name.equals("<init>") ? "" : "." + name).append('(');
            List<String> parameters = new ArrayList<>();
            for (Type parameter : Type.getArgumentTypes(type)) {
                parameters.add(parameter.getClassName());
            }
            text.append(String.join(", ", parameters)).append(')');
            return thrown.isEmpty() ? text.toString()
                    : text + " throws " + String.join(", ", thrown.stream().map(ClassPath::dotted).toList());
        }
    }

    /** Thrown when a class is not on the class path, so that nothing is concluded from the rest. */
    static final class MissingClass extends RuntimeException {
        MissingClass(String name) {
            super(dotted(name));
        }
    }

    private final Function<String, byte[]> files;
    private final Map<String, Optional<ClassNode>> known = new HashMap<>();
    private final Map<String, List<ClassNode>> lineages = new HashMap<>();

    /** @param files gives the class file for a name, or null if there is none */
    ClassPath(Function<String, byte[]> files) {
        this.files = files;
    }

    /** Null if there is none. */
    ClassNode find(String name) {
        return known.computeIfAbsent(name, key -> Optional.ofNullable(files.apply(key)).map(ClassPath::read)).orElse(null);
    }

    private static ClassNode read(byte[] file) {
        ClassNode type = new ClassNode();
        new ClassReader(file).accept(type, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return type;
    }

    /**
     * A class, then its superclasses, then all their interfaces.
     *
     * @throws MissingClass if one of them is not here
     */
    List<ClassNode> lineage(String name) {
        List<ClassNode> done = lineages.get(name);
        if (done != null) {
            return done;
        }
        Map<String, ClassNode> found = new LinkedHashMap<>();
        for (String next = name; next != null; next = found.get(next).superName) {
            if (found.put(next, existing(next)) != null) {
                break;
            }
        }
        List<String> interfaces = new ArrayList<>();
        found.values().forEach(type -> interfaces.addAll(type.interfaces));
        for (int i = 0; i < interfaces.size(); i++) {
            if (!found.containsKey(interfaces.get(i))) {
                ClassNode type = existing(interfaces.get(i));
                found.put(type.name, type);
                interfaces.addAll(type.interfaces);
            }
        }
        lineages.put(name, List.copyOf(found.values()));
        return lineages.get(name);
    }

    private ClassNode existing(String name) {
        ClassNode type = find(name);
        if (type == null) {
            throw new MissingClass(name);
        }
        return type;
    }

    /** Those of a class and of what it extends, except that constructors are not inherited. */
    List<Member> methods(String className, String name) {
        List<Member> methods = new ArrayList<>();
        for (ClassNode type : lineage(className)) {
            if (type.name.equals(className) || !name.equals("<init>")) {
                type.methods.stream().filter(m -> m.name.equals(name)).forEach(m -> methods.add(new Member(type, m)));
            }
        }
        return methods;
    }

    /** Null if there is none. */
    Member method(String className, String name, String type) {
        return methods(className, name).stream().filter(m -> m.type().equals(type)).findFirst().orElse(null);
    }

    /** Null if there is none. */
    Member field(String className, String name) {
        for (ClassNode type : lineage(className)) {
            for (FieldNode field : type.fields) {
                if (field.name.equals(name)) {
                    return new Member(type, field);
                }
            }
        }
        return null;
    }

    /** Those that a class has to implement: abstract ones, unless something it extends does it already. */
    List<Member> toImplement(String className) {
        List<Member> open = new ArrayList<>();
        List<ClassNode> lineage = lineage(className);
        for (ClassNode type : lineage) {
            for (MethodNode method : type.methods) {
                boolean isOpen = (method.access & Opcodes.ACC_ABSTRACT) != 0 && lineage.stream().flatMap(c -> c.methods.stream())
                        .noneMatch(m -> (m.access & Opcodes.ACC_ABSTRACT) == 0 && m.name.equals(method.name)
                                && m.desc.equals(method.desc));
                if (isOpen && open.stream().noneMatch(m -> m.name().equals(method.name) && m.type().equals(method.desc))
                        && find(OBJECT).methods.stream().noneMatch(
                                m -> m.name.equals(method.name) && m.desc.equals(method.desc))) {
                    open.add(new Member(type, method));
                }
            }
        }
        return open;
    }

    boolean isA(String className, String other) {
        return className.equals(other) || other.equals(OBJECT)
                || lineage(className).stream().anyMatch(type -> type.name.equals(other));
    }

    /** Whether a value of one type can be given where the other is asked for, as the compiler decides it. */
    boolean fits(Type value, Type asked) {
        if (value.equals(asked)) {
            return true;
        }
        int number = NUMBERS.indexOf(value.getSort());
        if (number >= 0 || value.getSort() == Type.CHAR) {
            return NUMBERS.indexOf(asked.getSort()) > (value.getSort() == Type.CHAR ? 1 : number);
        }
        return asked.getSort() == Type.OBJECT
                && (asked.getInternalName().equals(OBJECT) && value.getSort() >= Type.ARRAY
                        || value.getSort() == Type.OBJECT && isA(value.getInternalName(), asked.getInternalName()));
    }

    static String describe(ClassNode type) {
        boolean isInterface = (type.access & Opcodes.ACC_INTERFACE) != 0;
        return wordsFor(type.access & ~(isInterface ? Opcodes.ACC_ABSTRACT : 0) & ~Opcodes.ACC_SUPER)
                + (isInterface ? "interface " : "class ") + dotted(type.name);
    }

    static String dotted(String name) {
        return name.replace('/', '.');
    }

    private static String packageOf(String name) {
        return name.substring(0, Math.max(0, name.lastIndexOf('/')));
    }

    private static String wordsFor(int access) {
        return ((access & Opcodes.ACC_PUBLIC) != 0 ? "public " : "")
                + ((access & Opcodes.ACC_PROTECTED) != 0 ? "protected " : "")
                + ((access & Opcodes.ACC_PRIVATE) != 0 ? "private " : "")
                + ((access & Opcodes.ACC_STATIC) != 0 ? "static " : "")
                + ((access & Opcodes.ACC_ABSTRACT) != 0 ? "abstract " : "")
                + ((access & Opcodes.ACC_FINAL) != 0 ? "final " : "");
    }
}
