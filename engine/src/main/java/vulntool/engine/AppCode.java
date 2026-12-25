package vulntool.engine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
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
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;

/**
 * The classes in a Spring Boot JAR or WAR: its own and those of its libraries. The JAR is only read: nothing in it is
 * run or written to disk.
 */
final class AppCode implements AutoCloseable {
    private static final String SPRING = "org/springframework/";
    private static final int CLASS_CONSTANT = 7;
    private static final String BEAN = "Lorg/springframework/context/annotation/Bean;";
    /** On classes that Spring creates objects of. */
    private static final Set<String> COMPONENTS = Set.of(
            "Lorg/springframework/stereotype/Component;",
            "Lorg/springframework/stereotype/Service;",
            "Lorg/springframework/stereotype/Repository;",
            "Lorg/springframework/stereotype/Controller;",
            "Lorg/springframework/web/bind/annotation/RestController;",
            "Lorg/springframework/web/bind/annotation/ControllerAdvice;",
            "Lorg/springframework/web/bind/annotation/RestControllerAdvice;",
            "Lorg/springframework/context/annotation/Configuration;");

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
    private final Set<String> components = new TreeSet<>();
    private final Set<String> configured = new TreeSet<>();
    private final List<byte[]> usesSecurity = new ArrayList<>();
    private final Set<String> signsOfJackson = new HashSet<>();
    private boolean foundBeans;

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

    /**
     * Classes in libraries that Spring creates objects of, such as those in other modules of the application. Not those
     * of Spring itself.
     */
    Set<String> components() {
        findBeans();
        return components;
    }

    /** Classes that the Bean methods of libraries create or return. */
    Set<String> configured() {
        findBeans();
        return configured;
    }

    /** Those of the application itself. */
    List<ClassNode> applicationClasses() {
        return applicationFiles(".class").stream().map(file -> {
            ClassNode type = new ClassNode();
            new ClassReader(file).accept(type, ClassReader.SKIP_FRAMES);
            return type;
        }).toList();
    }

    /** Names of the classes in a library, with slashes, or null if no file has its usual name. */
    List<String> classesOf(MavenPackage library) {
        return libraries.stream().filter(l -> l.fileName().equals(fileNameOf(library))).findFirst()
                .map(classesByFolder::get).orElse(null);
    }

    /**
     * From the application, its libraries or the JDK. Null if none of them has it.
     *
     * @param className with slashes
     * @param without libraries to leave out
     */
    byte[] classFile(String className, Set<MavenPackage> without) {
        try {
            Path own = classes.resolve(className + ".class");
            if (Files.exists(own)) {
                return Files.readAllBytes(own);
            }
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return librariesByClass.getOrDefault(className, List.of()).stream()
                .filter(l -> without.stream().noneMatch(w -> l.fileName().equals(fileNameOf(w)))).findFirst()
                .map(l -> bytes(l, className)).orElseGet(() -> UpgradeCheck.jdkClass(className));
    }

    private static String fileNameOf(MavenPackage library) {
        return library.artifact() + "-" + library.version() + ".jar";
    }

    /** Whether two classes are in the same library, or both in the application's own classes. */
    boolean isSameLibrary(String className, String other) {
        return librariesByClass.getOrDefault(className.replace('.', '/'), List.of())
                .equals(librariesByClass.getOrDefault(other.replace('.', '/'), List.of()));
    }

    private void findBeans() {
        if (foundBeans) {
            return;
        }
        foundBeans = true;
        for (byte[] type : applicationFiles(".class")) {
            addIfItUsesSecurity(type);
            addSignsOfJackson(type);
        }
        for (Library library : libraries) {
            for (String name : classesByFolder.get(library)) {
                byte[] type = bytes(library, name);
                if (!name.startsWith(Jackson.FOLDER + "databind/") && !name.startsWith(Jackson.FOLDER + "annotation/")) {
                    addSignsOfJackson(type);
                }
                // Most classes have nothing to do with Spring, and this is faster than reading them.
                if (contains(type, SPRING)) {
                    if (!name.startsWith(SPRING)) {
                        addIfItUsesSecurity(type);
                    }
                    new ClassReader(type).accept(new BeanFinder(name), ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                }
            }
        }
    }

    /** Those of {@link Jackson#signs} that a class outside Jackson itself has. */
    Set<String> signsOfJackson() {
        findBeans();
        return signsOfJackson;
    }

    private void addSignsOfJackson(byte[] type) {
        if (contains(type, Jackson.FOLDER)) {
            Jackson.signs().stream().filter(sign -> contains(type, sign)).forEach(signsOfJackson::add);
        }
    }

    private void addIfItUsesSecurity(byte[] type) {
        if (contains(type, SPRING + "security/") || contains(type, "PathMatchConfigurer")) {
            usesSecurity.add(type);
        }
    }

    private List<byte[]> applicationFiles(String ending) {
        try (Stream<Path> files = Files.walk(classes)) {
            List<byte[]> found = new ArrayList<>();
            for (Path file : files.filter(f -> f.toString().endsWith(ending)).sorted().toList()) {
                found.add(Files.readAllBytes(file));
            }
            return found;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /** Those outside Spring that use Spring Security. */
    List<ClassNode> securityClasses() {
        findBeans();
        return usesSecurity.stream().map(type -> {
            ClassNode node = new ClassNode();
            new ClassReader(type).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return node;
        }).toList();
    }

    /** @param className with slashes, of Spring Security or PathMatchConfigurer */
    boolean mentionsOutsideSpring(String className) {
        findBeans();
        return usesSecurity.stream().anyMatch(type -> contains(type, className));
    }

    /** @param className with slashes */
    boolean hasLibraryClass(String className) {
        return librariesByClass.containsKey(className);
    }

    /** Whether Spring Boot sets up Spring Security, and neither the code nor the settings mention that they stop it. */
    boolean usesSpringBootSecurity() {
        String name = "SecurityAutoConfiguration";
        return librariesByClass.keySet().stream()
                .anyMatch(c -> c.startsWith(SPRING + "boot/") && c.endsWith("/" + name))
                && Stream.of(".class", ".properties", ".yml", ".yaml").flatMap(e -> applicationFiles(e).stream())
                        .noneMatch(file -> contains(file, name));
    }

    private static boolean contains(byte[] bytes, String text) {
        byte[] wanted = text.getBytes(StandardCharsets.ISO_8859_1);
        for (int i = 0; i <= bytes.length - wanted.length; i++) {
            if (bytes[i] == wanted[0] && Arrays.equals(bytes, i, i + wanted.length, wanted, 0, wanted.length)) {
                return true;
            }
        }
        return false;
    }

    private final class BeanFinder extends ClassVisitor {
        private final String className;

        BeanFinder(String className) {
            super(Opcodes.ASM9);
            this.className = className;
        }

        @Override
        public AnnotationVisitor visitAnnotation(String type, boolean visible) {
            if (COMPONENTS.contains(type) && !className.startsWith(SPRING)) {
                components.add(className.replace('/', '.'));
            }
            return null;
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String types, String generic, String[] thrown) {
            return new MethodVisitor(Opcodes.ASM9) {
                private boolean isBean;

                @Override
                public AnnotationVisitor visitAnnotation(String type, boolean visible) {
                    if (type.equals(BEAN)) {
                        isBean = true;
                        Type returned = Type.getReturnType(types);
                        if (returned.getSort() == Type.OBJECT) {
                            configured.add(returned.getClassName());
                        }
                    }
                    return null;
                }

                @Override
                public void visitTypeInsn(int instruction, String type) {
                    if (isBean && instruction == Opcodes.NEW) {
                        configured.add(type.replace('/', '.'));
                    }
                }
            };
        }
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
        return new ClassReader(bytes(library, className));
    }

    private static byte[] bytes(Library library, String className) {
        try {
            return Files.readAllBytes(library.root().resolve(className + ".class"));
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
