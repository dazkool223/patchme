package vulntool.engine;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.util.Textifier;
import org.objectweb.asm.util.TraceMethodVisitor;

/** Finds the methods whose code differs between two versions of a library. */
final class VersionComparison {
    private VersionComparison() {
    }

    /** Methods of the version before the fix that the fix changed or removed. */
    static Set<VulnerableMethod> changed(byte[] before, byte[] fixed, Limits limits) throws IOException {
        Map<String, byte[]> old = classesIn(before, limits);
        Map<String, byte[]> latest = classesIn(fixed, limits);
        Set<VulnerableMethod> changed = new TreeSet<>();
        old.forEach((file, code) -> {
            byte[] newCode = latest.get(file);
            if (newCode == null || !Arrays.equals(code, newCode)) {
                Map<String, String> newMethods = newCode == null ? Map.of() : methodsIn(newCode);
                String className = file.substring(0, file.length() - ".class".length()).replace('/', '.');
                methodsIn(code).forEach((method, body) -> {
                    if (!body.equals(newMethods.get(method))) {
                        changed.add(new VulnerableMethod(className, method.substring(0, method.indexOf('('))));
                    }
                });
            }
        });
        return changed;
    }

    /** Class files by their name in the JAR. */
    static Map<String, byte[]> classesIn(byte[] jar, Limits limits) throws IOException {
        Map<String, byte[]> classes = new HashMap<>();
        long unpacked = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(jar))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (entry.getName().endsWith(".class") && !entry.getName().startsWith("META-INF/")) {
                    byte[] code = zip.readNBytes((int) Math.min(Integer.MAX_VALUE - 8, limits.libraryBytes() + 1));
                    unpacked += code.length;
                    if (unpacked > limits.libraryBytes()) {
                        throw new IOException("too large");
                    }
                    classes.put(entry.getName(), code);
                }
            }
        }
        return classes;
    }

    /** The code of each method by its name and types, without line numbers. */
    private static Map<String, String> methodsIn(byte[] code) {
        ClassNode type = new ClassNode();
        new ClassReader(code).accept(type, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        Map<String, String> methods = new HashMap<>();
        for (MethodNode method : type.methods) {
            // The compiler numbers lambdas, so a new one renames those after it. A change inside one is still seen,
            // because its code counts as that of the method it is in.
            String lambdaOf = method.name.startsWith("lambda$") ? method.name.split("\\$")[1] : null;
            if (method.name.equals("<clinit>") || (method.access & Opcodes.ACC_SYNTHETIC) != 0 && lambdaOf == null) {
                continue;
            }
            Textifier text = new Textifier();
            method.accept(new TraceMethodVisitor(text));
            StringWriter body = new StringWriter();
            text.print(new PrintWriter(body, true));
            String normal = body.toString().replaceAll("lambda\\$(\\w+)\\$\\d+", "lambda");
            if (lambdaOf == null) {
                methods.merge(method.name + method.desc, normal, String::concat);
            } else {
                type.methods.stream().filter(m -> m.name.equals(lambdaOf)).findFirst()
                        .ifPresent(m -> methods.merge(m.name + m.desc, normal, String::concat));
            }
        }
        return methods;
    }
}
