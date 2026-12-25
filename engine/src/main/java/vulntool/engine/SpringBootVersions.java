package vulntool.engine;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import vulntool.engine.JsonHttp.LookupException;

/** Finds the versions of the libraries that a version of Spring Boot sets. */
final class SpringBootVersions {
    /** Lists can include other lists. Those of Spring Boot are two deep. */
    private static final int DEEPEST = 5;

    private final MavenCentral mavenCentral;

    SpringBootVersions(MavenCentral mavenCentral) {
        this.mavenCentral = mavenCentral;
    }

    /**
     * Versions by the name of the package.
     *
     * @throws LookupException if they cannot all be found
     */
    Map<String, String> setBy(String springBoot) {
        try {
            return in(new MavenPackage(Instructions.SPRING_BOOT, "spring-boot-dependencies", springBoot), 0);
        } catch (LookupException e) {
            throw new LookupException("The versions that Spring Boot " + springBoot + " sets are not known: " + e.getMessage());
        }
    }

    private Map<String, String> in(MavenPackage list, int depth) {
        byte[] file = mavenCentral.pomOf(list);
        List<Pom.Managed> managed = file == null || depth > DEEPEST ? null : Pom.managedIn(file);
        if (managed == null) {
            throw new LookupException(list.name() + ":" + list.version() + " could not be read");
        }
        Map<String, String> versions = new HashMap<>();
        // In Maven, what a list says itself goes before what it includes, and then the first one counts.
        managed.stream().filter(m -> !m.isList())
                .forEach(m -> versions.putIfAbsent(m.dependency().name(), m.dependency().version()));
        Parallel.map(managed.stream().filter(Pom.Managed::isList).toList(), m -> in(m.dependency(), depth + 1))
                .forEach(included -> included.forEach(versions::putIfAbsent));
        return versions;
    }
}
