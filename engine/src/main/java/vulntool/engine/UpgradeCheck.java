package vulntool.engine;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;

/** Shows for each Upgrade which of the application's own code it breaks. */
final class UpgradeCheck {
    private final AppCode code;
    private final MavenCentral mavenCentral;
    private final Limits limits;
    private final List<ClassNode> application;

    private UpgradeCheck(AppCode code, MavenCentral mavenCentral, Limits limits) {
        this.code = code;
        this.mavenCentral = mavenCentral;
        this.limits = limits;
        this.application = code.applicationClasses();
    }

    /** @throws AnalysisException if the file is not safe to read */
    static List<Upgrade> addTo(List<Upgrade> upgrades, Set<MavenPackage> dependencies, Path file,
            MavenCentral mavenCentral, Limits limits) {
        if (upgrades.isEmpty()) {
            return upgrades;
        }
        if (!Jar.looksLikeOne(file)) {
            return all(upgrades, "Needs the built JAR, not an SBOM");
        }
        try (AppCode code = AppCode.open(file, limits)) {
            if (code.classes() == null) {
                return all(upgrades, "Not a Spring Boot JAR with classes of its own");
            }
            UpgradeCheck check = new UpgradeCheck(code, mavenCentral, limits);
            // One after another, because the new versions of all libraries together can need much memory.
            List<Upgrade> checked = new ArrayList<>();
            for (Upgrade upgrade : upgrades) {
                checked.add(upgrade.withCodeCheck(check.of(upgrade, dependencies)));
            }
            return checked;
        } catch (AnalysisException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            return all(upgrades, "The code could not be read: " + e.getMessage());
        }
    }

    private static List<Upgrade> all(List<Upgrade> upgrades, String reason) {
        return upgrades.stream().map(u -> u.withCodeCheck(CodeCheck.unknown(reason))).toList();
    }

    /** The new version of a library, or why there is none. */
    private record NewLibrary(MavenPackage old, Map<String, byte[]> classes, String failure) {
    }

    private CodeCheck of(Upgrade upgrade, Set<MavenPackage> dependencies) {
        // The new version of each library that moves.
        Map<MavenPackage, String> moves = new LinkedHashMap<>();
        List<String> notChecked = new ArrayList<>();
        upgrade.packages().stream().map(name -> name.split(":"))
                .forEach(name -> moves.put(new MavenPackage(name[0], name[1], upgrade.from()), upgrade.to()));
        if (upgrade.isSpringBoot()) {
            try {
                moves.putAll(movedBySpringBoot(upgrade, dependencies));
            } catch (JsonHttp.LookupException e) {
                notChecked.add(e.getMessage());
            }
        }
        Set<String> upgraded = new HashSet<>();
        Map<String, byte[]> latest = new HashMap<>();
        for (NewLibrary library : Parallel.map(moves.entrySet(), move -> download(move.getKey(), move.getValue()))) {
            if (library.failure() != null) {
                notChecked.add(library.failure());
            } else {
                upgraded.addAll(code.classesOf(library.old()));
                latest.putAll(library.classes());
            }
        }
        ClassPath before = new ClassPath(name -> code.classFile(name, Set.of()));
        ClassPath after = new ClassPath(name -> latest.containsKey(name) ? latest.get(name)
                : upgraded.contains(name) ? code.classFile(name, moves.keySet()) : code.classFile(name, Set.of()));
        BrokenCode broken = new BrokenCode(before, after, upgraded, latest.keySet());
        application.forEach(broken::check);
        if (!broken.missing().isEmpty()) {
            notChecked.add("The new version needs classes that the application does not have yet: "
                    + String.join(", ", broken.missing()));
        }
        return CodeCheck.of(broken.changes(), notChecked);
    }

    /** Those that are at the version it sets now. If one is not, the project gives the version itself, and that wins. */
    private Map<MavenPackage, String> movedBySpringBoot(Upgrade upgrade, Set<MavenPackage> dependencies) {
        SpringBootVersions versions = new SpringBootVersions(mavenCentral);
        Map<String, String> now = versions.setBy(upgrade.from());
        Map<String, String> then = versions.setBy(upgrade.to());
        Map<MavenPackage, String> moves = new LinkedHashMap<>();
        for (MavenPackage library : dependencies) {
            String version = then.get(library.name());
            if (library.version().equals(now.get(library.name())) && version != null && !version.equals(library.version())) {
                moves.put(library, version);
            }
        }
        return moves;
    }

    private NewLibrary download(MavenPackage old, String version) {
        MavenPackage latest = old.at(version);
        String name = latest.name() + ":" + version;
        if (code.classesOf(old) == null) {
            return new NewLibrary(old, null, old.name() + ":" + old.version() + " was not found in the JAR by its file name");
        }
        try {
            byte[] jar = mavenCentral.jarOf(latest);
            if (jar == null) {
                return new NewLibrary(old, null, name + " is not on Maven Central");
            }
            Map<String, byte[]> classes = new HashMap<>();
            VersionComparison.classesIn(jar, limits)
                    .forEach((file, bytes) -> classes.put(file.substring(0, file.length() - ".class".length()), bytes));
            return new NewLibrary(old, classes, null);
        } catch (JsonHttp.LookupException e) {
            return new NewLibrary(old, null, name + " could not be downloaded: " + e.getMessage());
        } catch (IOException e) {
            return new NewLibrary(old, null, name + " could not be read: " + e.getMessage());
        }
    }

    /** From the Java that runs this, which can be newer than that of the application. Null if it has no such class. */
    static byte[] jdkClass(String name) {
        try (InputStream file = ClassLoader.getPlatformClassLoader().getResourceAsStream(name + ".class")) {
            return file == null ? null : file.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
