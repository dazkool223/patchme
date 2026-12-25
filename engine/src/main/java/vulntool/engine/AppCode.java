package vulntool.engine;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * The classes in a Spring Boot JAR or WAR: its own and those of its libraries. The JAR is only read: nothing in it is
 * run or written to disk.
 */
final class AppCode implements AutoCloseable {
    private static final String SPRING = "org/springframework/";
    private static final int CLASS_CONSTANT = 7;

    /** A JAR inside the JAR. */
    private record Library(String fileName, Path root) {
    }

    private final List<FileSystem> open = new ArrayList<>();
    private final List<Library> libraries = new ArrayList<>();
    private final Map<String, List<Library>> librariesByClass = new HashMap<>();
    private final Map<Library, List<String>> classesByFolder = new HashMap<>();
    private final List<String> unreadable;
    private Path classes;
    private Set<Library> usedBySpring;

    private AppCode(List<String> unreadable) {
        this.unreadable = unreadable;
    }

    /**
     * @throws IOException if it cannot be read
     * @throws AnalysisException if it is not safe to read
     */
    static AppCode open(Path jar, Limits limits) throws IOException {
        AppCode code = new AppCode(Jar.unreadableLibraries(jar, limits));
        try {
            code.load(jar);
            return code;
        } catch (IOException | RuntimeException e) {
            code.close();
            throw e;
        }
    }

    private void load(Path jar) throws IOException {
        FileSystem outer = opened(jar);
        for (String folder : List.of("BOOT-INF", "WEB-INF")) {
            if (classes == null && Files.isDirectory(outer.getPath("/" + folder + "/classes"))) {
                classes = outer.getPath("/" + folder + "/classes");
            }
        }
        if (classes == null) {
            return;
        }
        for (String folder : List.of("lib", "lib-provided")) {
            Path directory = classes.resolveSibling(folder);
            if (Files.isDirectory(directory)) {
                try (DirectoryStream<Path> jars = Files.newDirectoryStream(directory, "*.jar")) {
                    for (Path library : jars) {
                        if (!unreadable.contains(library.getFileName().toString())) {
                            add(new Library(library.getFileName().toString(), opened(library).getPath("/")));
                        }
                    }
                }
            }
        }
    }

    private FileSystem opened(Path archive) throws IOException {
        FileSystem files = FileSystems.newFileSystem(archive);
        open.add(files);
        return files;
    }

    private void add(Library library) throws IOException {
        libraries.add(library);
        List<String> names = new ArrayList<>();
        try (Stream<Path> files = Files.walk(library.root())) {
            files.map(file -> file.toString().substring(1))
                    .filter(file -> file.endsWith(".class") && !file.startsWith("META-INF/"))
                    .map(file -> file.substring(0, file.length() - ".class".length())).forEach(names::add);
        }
        names.forEach(name -> librariesByClass.computeIfAbsent(name, key -> new ArrayList<>()).add(library));
        classesByFolder.put(library, names);
    }

    /** The folder with the classes of the application itself, or null if this is not a Spring Boot JAR. */
    Path classes() {
        return classes;
    }

    /** The top folder of every library that can be read. */
    List<Path> libraries() {
        return libraries.stream().map(Library::root).toList();
    }

    /** File names of damaged libraries. */
    List<String> unreadable() {
        return unreadable;
    }

    /** Those that are in the library, or in any if it is not known which file it is. */
    SortedSet<VulnerableMethod> find(Set<FixCommit.Change> changes, MavenPackage dependency) {
        List<Library> named = libraries.stream()
                .filter(l -> l.fileName().startsWith(dependency.artifact() + "-" + dependency.version())).toList();
        SortedSet<VulnerableMethod> found = new TreeSet<>();
        for (FixCommit.Change change : changes) {
            // The repository has folders above that of the package. How many differs.
            for (String name = change.sourceFile(); name != null; name = withoutFirstFolder(name)) {
                List<Library> having = librariesByClass.getOrDefault(name, List.of()).stream()
                        .filter(l -> named.isEmpty() || named.contains(l)).toList();
                if (!having.isEmpty()) {
                    found.addAll(methodsIn(having.get(0), name, change.method()));
                    break;
                }
            }
        }
        return found;
    }

    /** Those that are in a library here. */
    SortedSet<VulnerableMethod> find(Set<VulnerableMethod> methods) {
        SortedSet<VulnerableMethod> found = new TreeSet<>();
        for (VulnerableMethod method : methods) {
            String name = method.className().replace('.', '/');
            if (librariesByClass.containsKey(name)
                    && methodNames(librariesByClass.get(name).get(0), name).contains(method.name())) {
                found.add(method);
            }
        }
        return found;
    }

    private static String withoutFirstFolder(String path) {
        int end = path.indexOf('/');
        return end < 0 ? null : path.substring(end + 1);
    }

    /** In a class or the classes nested in it, because a source file holds them all. */
    private List<VulnerableMethod> methodsIn(Library library, String className, String method) {
        List<VulnerableMethod> found = new ArrayList<>();
        for (String name : classesByFolder.get(library)) {
            if (name.equals(className) || name.startsWith(className + "$")) {
                boolean constructor = method.equals(name.substring(Math.max(name.lastIndexOf('/'), name.lastIndexOf('$')) + 1));
                String wanted = constructor ? "<init>" : method;
                if (methodNames(library, name).contains(wanted)) {
                    found.add(new VulnerableMethod(name.replace('/', '.'), wanted));
                }
            }
        }
        return found;
    }

    private static Set<String> methodNames(Library library, String className) {
        Set<String> names = new HashSet<>();
        read(library, className).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String types, String generic, String[] thrown) {
                names.add(name);
                return null;
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG);
        return names;
    }

    private static ClassReader read(Library library, String className) {
        try {
            return new ClassReader(Files.readAllBytes(library.root().resolve(className + ".class")));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /**
     * Whether Spring, or a library it uses, mentions a class of the same library. Then its methods can run without a
     * call from an Endpoint: to read the request, to check who sent it, or to write a log.
     */
    synchronized boolean isUsedBySpring(String className) {
        if (usedBySpring == null) {
            usedBySpring = findUsedBySpring();
        }
        return librariesByClass.getOrDefault(className.replace('.', '/'), List.of()).stream().anyMatch(usedBySpring::contains);
    }

    private Set<Library> findUsedBySpring() {
        Set<Library> used = new HashSet<>();
        libraries.stream().filter(l -> classesByFolder.get(l).stream().anyMatch(name -> name.startsWith(SPRING)))
                .forEach(used::add);
        Deque<Library> next = new ArrayDeque<>(used);
        while (!next.isEmpty()) {
            Library library = next.poll();
            Set<String> mentioned = new HashSet<>();
            for (String name : classesByFolder.get(library)) {
                addMentioned(read(library, name), mentioned);
            }
            mentioned.stream().flatMap(name -> librariesByClass.getOrDefault(name, List.of()).stream())
                    .filter(used::add).forEach(next::add);
        }
        return used;
    }

    private static void addMentioned(ClassReader type, Set<String> to) {
        char[] buffer = new char[type.getMaxStringLength()];
        for (int i = 1; i < type.getItemCount(); i++) {
            int item = type.getItem(i);
            if (item > 0 && type.readByte(item - 1) == CLASS_CONSTANT) {
                to.add(type.readUTF8(item, buffer));
            }
        }
    }

    @Override
    public void close() throws IOException {
        // Libraries before the JAR they are in.
        Collections.reverse(open);
        for (FileSystem files : open) {
            files.close();
        }
    }
}
