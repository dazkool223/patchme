package vulntool.engine;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import vulntool.engine.JsonHttp.LookupException;

/** Works out what a built JAR or WAR depends on. The JAR is only read: nothing in it is run or written to disk. */
final class Jar {
    private static final Pattern LIBRARY = Pattern.compile("(BOOT-INF/lib|WEB-INF/lib|WEB-INF/lib-provided)/[^/]+\\.jar");
    private static final Pattern MAVEN_DETAILS = Pattern.compile("META-INF/maven/[^/]+/[^/]+/pom\\.properties");
    private static final Pattern POM = Pattern.compile("META-INF/maven/[^/]+/[^/]+/pom\\.xml");
    private static final Pattern UNSAFE_PATH = Pattern.compile("[/\\\\].*|[A-Za-z]:.*|(.*[/\\\\])?\\.\\.([/\\\\].*)?");

    private final Path file;
    private final DepsDevClient depsDev;
    private final Limits limits;
    private final Set<MavenPackage> packages = new LinkedHashSet<>();
    private final Set<Gap> gaps = new LinkedHashSet<>();
    private long unpacked;

    private Jar(Path file, DepsDevClient depsDev, Limits limits) {
        this.file = file;
        this.depsDev = depsDev;
        this.limits = limits;
    }

    static boolean looksLikeOne(Path file) {
        String name = file.getFileName().toString().toLowerCase();
        if (name.endsWith(".jar") || name.endsWith(".war")) {
            return true;
        }
        try (InputStream in = Files.newInputStream(file)) {
            return in.read() == 'P' && in.read() == 'K';
        } catch (IOException e) {
            return false;
        }
    }

    static Dependencies read(Path file, DepsDevClient depsDev, Limits limits) {
        if (!Files.isReadable(file)) {
            throw new AnalysisException("Could not read " + file);
        }
        try (ZipFile zip = new ZipFile(file.toFile())) {
            return new Jar(file, depsDev, limits).read(zip);
        } catch (IOException e) {
            throw new AnalysisException(file + " is not a readable JAR", e);
        }
    }

    /**
     * Unpacks everything once in memory, because an SBOM in the JAR lets {@link #read} skip that.
     *
     * @return the file names of libraries that are damaged
     * @throws AnalysisException if the file cannot be read or is not safe to read
     */
    static List<String> unreadableLibraries(Path file, Limits limits) {
        Jar jar = new Jar(file, null, limits);
        List<String> unreadable = new ArrayList<>();
        try (ZipFile zip = new ZipFile(file.toFile())) {
            List<? extends ZipEntry> entries = Collections.list(zip.entries());
            jar.checkCount(entries.size());
            for (ZipEntry entry : entries) {
                jar.checkPath(entry.getName());
                byte[] content = jar.read(zip, entry);
                if (LIBRARY.matcher(entry.getName()).matches()) {
                    try {
                        jar.mavenDetailsIn(content);
                    } catch (IOException e) {
                        unreadable.add(entry.getName().substring(entry.getName().lastIndexOf('/') + 1));
                    }
                }
            }
        } catch (IOException e) {
            throw new AnalysisException(file + " is not a readable JAR", e);
        }
        return unreadable;
    }

    private Dependencies read(ZipFile zip) throws IOException {
        List<? extends ZipEntry> entries = Collections.list(zip.entries());
        checkCount(entries.size());
        entries.forEach(entry -> checkPath(entry.getName()));

        byte[] sbom = embeddedSbom(zip);
        if (sbom != null) {
            return Sbom.parse(sbom, "The SBOM inside " + file);
        }
        if (entries.stream().anyMatch(e -> e.getName().startsWith("BOOT-INF/") || e.getName().startsWith("WEB-INF/"))) {
            readLibraries(zip, entries);
        } else {
            readPlainJar(zip, entries);
        }
        for (ZipEntry entry : entries) {
            if (entry.getName().endsWith(".jar") && !LIBRARY.matcher(entry.getName()).matches()) {
                gaps.add(Gap.ofPackage(entry.getName(), null, "Outside the library folder, so it was not opened"));
            }
        }
        return new Dependencies(packages, gaps, buildTool(zip, entries), declared(zip, entries));
    }

    /** Spring Boot 3.3 and later put the build's SBOM in the JAR if the CycloneDX plugin is used. */
    private byte[] embeddedSbom(ZipFile zip) throws IOException {
        Attributes manifest = manifest(zip);
        String location = manifest.getValue("Sbom-Location");
        ZipEntry sbom = location == null ? null : zip.getEntry(location);
        return sbom != null && "CycloneDX".equals(manifest.getValue("Sbom-Format")) ? read(zip, sbom) : null;
    }

    private Attributes manifest(ZipFile zip) throws IOException {
        ZipEntry entry = zip.getEntry(JarFile.MANIFEST_NAME);
        return entry == null ? new Attributes()
                : new Manifest(new ByteArrayInputStream(read(zip, entry))).getMainAttributes();
    }

    /** Maven leaves its name in what it builds, or the pom.xml; several are those of bundled libraries. Spring Boot's Gradle plugin leaves only Spring Boot's. */
    private BuildTool buildTool(ZipFile zip, List<? extends ZipEntry> entries) throws IOException {
        Attributes manifest = manifest(zip);
        String createdBy = manifest.getValue("Created-By");
        if (createdBy != null && createdBy.contains("Maven")
                || entries.stream().filter(e -> POM.matcher(e.getName()).matches()).count() == 1) {
            return BuildTool.MAVEN;
        }
        return manifest.getValue("Spring-Boot-Version") != null ? BuildTool.GRADLE : null;
    }

    /** From the pom.xml that Maven puts in a JAR. Null if there is not exactly one, as in a shaded JAR. */
    private Set<String> declared(ZipFile zip, List<? extends ZipEntry> entries) throws IOException {
        List<? extends ZipEntry> poms = entries.stream().filter(e -> POM.matcher(e.getName()).matches()).toList();
        return poms.size() == 1 ? Pom.declaredIn(read(zip, poms.get(0))) : null;
    }

    private void readLibraries(ZipFile zip, List<? extends ZipEntry> entries) throws IOException {
        List<Library> unidentified = new ArrayList<>();
        for (ZipEntry entry : entries) {
            if (!LIBRARY.matcher(entry.getName()).matches()) {
                continue;
            }
            String name = entry.getName().substring(entry.getName().lastIndexOf('/') + 1);
            byte[] content = read(zip, entry);
            List<MavenPackage> inside;
            try {
                inside = mavenDetailsIn(content);
            } catch (IOException e) {
                gaps.add(Gap.ofPackage(name, null, "Not a readable JAR"));
                continue;
            }
            MavenPackage itself = namedLike(name, inside);
            if (itself == null) {
                unidentified.add(new Library(name, sha1(content)));
            } else {
                packages.add(itself);
            }
            inside.stream().filter(p -> !p.equals(itself)).forEach(
                    p -> gaps.add(Gap.ofPackage(p.name(), p.version(), "Bundled inside " + name)));
        }
        Parallel.map(unidentified, this::identify).forEach(found -> {
            if (found instanceof Gap gap) {
                gaps.add(gap);
            } else {
                packages.add((MavenPackage) found);
            }
        });
    }

    private void readPlainJar(ZipFile zip, List<? extends ZipEntry> entries) throws IOException {
        for (ZipEntry entry : entries) {
            if (MAVEN_DETAILS.matcher(entry.getName()).matches()) {
                addMavenDetails(read(zip, entry), packages);
            }
        }
        gaps.add(Gap.ofPackage(file.getFileName().toString(), null,
                "Not a Spring Boot JAR, so only libraries that left Maven details in it were checked"));
    }

    /** The package a library is, or a gap saying why that is not known. */
    private Record identify(Library library) {
        List<MavenPackage> matches;
        try {
            matches = depsDev.packagesWithSha1(library.sha1());
        } catch (LookupException e) {
            return Gap.ofFailedLookup(library.name(), null, e.getMessage());
        }
        if (matches.isEmpty()) {
            return Gap.ofPackage(library.name(), null, "No Maven details inside, and deps.dev does not know it");
        }
        MavenPackage match = matches.size() == 1 ? matches.get(0) : namedLike(library.name(), matches);
        return match != null ? match
                : Gap.ofPackage(library.name(), null, "Its checksum matches several packages");
    }

    /** The one package the file is named after, or null. A JAR can also hold the details of libraries bundled in it. */
    private static MavenPackage namedLike(String fileName, List<MavenPackage> candidates) {
        List<MavenPackage> matches = candidates.stream()
                .filter(p -> fileName.startsWith(p.artifact() + "-" + p.version())).toList();
        return matches.size() == 1 ? matches.get(0) : null;
    }

    private List<MavenPackage> mavenDetailsIn(byte[] library) throws IOException {
        if (!hasEndRecord(library)) {
            throw new ZipException("truncated");
        }
        Set<MavenPackage> found = new LinkedHashSet<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(library))) {
            int count = 0;
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                checkCount(++count);
                checkPath(entry.getName());
                if (MAVEN_DETAILS.matcher(entry.getName()).matches()) {
                    addMavenDetails(read(zip, entry.getName()), found);
                } else {
                    skip(zip);
                }
            }
        } catch (IllegalArgumentException e) {
            throw new ZipException("bad entry name");
        }
        return List.copyOf(found);
    }

    /** Reading from the front does not notice that the end of an archive is missing. */
    private static boolean hasEndRecord(byte[] zip) {
        for (int i = zip.length - 22; i >= Math.max(0, zip.length - 22 - 0xFFFF); i--) {
            if (zip[i] == 'P' && zip[i + 1] == 'K' && zip[i + 2] == 5 && zip[i + 3] == 6) {
                return true;
            }
        }
        return false;
    }

    private static void addMavenDetails(byte[] pomProperties, Set<MavenPackage> to) throws IOException {
        Properties properties = new Properties();
        properties.load(new ByteArrayInputStream(pomProperties));
        String group = properties.getProperty("groupId");
        String artifact = properties.getProperty("artifactId");
        String version = properties.getProperty("version");
        if (group != null && artifact != null && version != null) {
            to.add(new MavenPackage(group, artifact, version));
        }
    }

    private byte[] read(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            return read(in, entry.getName());
        }
    }

    private byte[] read(InputStream in, String name) throws IOException {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
            countUnpacked(n);
            content.write(buffer, 0, n);
            if (content.size() > limits.libraryBytes()) {
                throw new AnalysisException(
                        name + " is larger than " + limits.libraryBytes() + " bytes, which is not accepted");
            }
        }
        return content.toByteArray();
    }

    private void skip(InputStream in) throws IOException {
        byte[] buffer = new byte[8192];
        for (int n = in.read(buffer); n >= 0; n = in.read(buffer)) {
            countUnpacked(n);
        }
    }

    private void countUnpacked(int bytes) {
        unpacked += bytes;
        if (unpacked > limits.unpackedBytes()) {
            throw new AnalysisException(
                    file + " unpacks to more than " + limits.unpackedBytes() + " bytes, which is not accepted");
        }
    }

    private void checkCount(int entries) {
        if (entries > limits.entries()) {
            throw new AnalysisException(file + " holds more than " + limits.entries() + " files, which is not accepted");
        }
    }

    private void checkPath(String path) {
        if (UNSAFE_PATH.matcher(path).matches()) {
            throw new AnalysisException(file + " contains an unsafe path: " + path);
        }
    }

    private static byte[] sha1(byte[] content) {
        try {
            return MessageDigest.getInstance("SHA-1").digest(content);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Library(String name, byte[] sha1) {
    }
}
