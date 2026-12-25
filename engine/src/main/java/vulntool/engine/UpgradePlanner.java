package vulntool.engine;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.maven.artifact.versioning.ComparableVersion;
import vulntool.engine.JsonHttp.LookupException;

/**
 * Turns Findings into as few changes to the build as is safe. A suggested version is at or above the fix in an
 * advisory, and has been published: an advisory can name a version that never was.
 */
final class UpgradePlanner {
    /** A version can have problems of its own, whose fix can have problems of its own, and so on. */
    private static final int MOST_STEPS = 5;
    private static final Pattern PRE_RELEASE =
            Pattern.compile("(?i).*[.-](alpha|beta|rc|cr|m|milestone|pre|preview|snapshot)[.-]?\\d*$");

    /** For one kind of Java, such as 32.0.0-jre and 32.0.0-android of Guava, or 12.2.0.jre11 of a database driver. */
    private static final Pattern VARIANT = Pattern.compile("(?i)[.-](android|(?:jre|jdk)\\d*)$");

    private final OsvClient osv;
    private final DepsDevClient depsDev;
    private final Map<MavenPackage, Optional<List<JsonNode>>> advisories = new ConcurrentHashMap<>();
    private final Map<String, Optional<List<String>>> versions = new ConcurrentHashMap<>();

    UpgradePlanner(OsvClient osv, DepsDevClient depsDev) {
        this.osv = osv;
        this.depsDev = depsDev;
    }

    /**
     * @param findings most urgent first
     * @return Spring Boot first and new major versions last, and otherwise in the order of the findings
     */
    List<Upgrade> plan(List<Finding> findings, Dependencies dependencies) {
        // A fix that needs a new major version should not be forced on someone who only wants the easy ones.
        Map<String, List<Finding>> groups = new LinkedHashMap<>();
        for (Finding finding : findings) {
            if (finding.fixedVersion() != null) {
                groups.computeIfAbsent(family(finding.dependency()) + " " + major(finding.fixedVersion()),
                        key -> new ArrayList<>()).add(finding);
            }
        }
        List<Upgrade> drafts = Parallel.map(groups.values(), group -> draft(group, findings, dependencies))
                .stream().flatMap(List::stream).toList();
        return inOrder(drafts.stream().sorted(Comparator.comparing(Upgrade::newMajorVersion)).toList());
    }

    /**
     * Spring Boot goes first. It sets the versions of many libraries, and may call methods that a newer version of one
     * of them no longer has: Spring Boot 3.2.0 does not start with Logback 1.5.34.
     */
    private static List<Upgrade> inOrder(List<Upgrade> drafts) {
        Optional<Upgrade> springBoot = drafts.stream().filter(d -> d.isSpringBoot() && !d.newMajorVersion()).findFirst();
        List<Upgrade> upgrades = new ArrayList<>();
        springBoot.ifPresent(first -> upgrades.add(first.numbered(1, null)));
        for (Upgrade draft : drafts) {
            if (springBoot.isEmpty() || draft != springBoot.get()) {
                Integer after = springBoot.isPresent() && !draft.isSpringBoot() ? 1 : null;
                upgrades.add(draft.numbered(upgrades.size() + 1, after));
            }
        }
        return upgrades;
    }

    /** Usually one upgrade, for the vulnerable libraries and those released with them. */
    private List<Upgrade> draft(List<Finding> group, List<Finding> all, Dependencies dependencies) {
        List<MavenPackage> vulnerable = group.stream().map(Finding::dependency).distinct().toList();
        String to = cleanestVersion(vulnerable, highestFix(group));
        if (to == null) {
            if (vulnerable.size() == 1) {
                return List.of();
            }
            // They have no version in common, so each moves on its own.
            return vulnerable.stream().flatMap(p -> draft(
                    group.stream().filter(f -> f.dependency().equals(p)).toList(), all, dependencies).stream()).toList();
        }
        List<MavenPackage> together = new ArrayList<>();
        for (MavenPackage p : dependencies.packages()) {
            if (vulnerable.contains(p) || family(p).equals(family(vulnerable.get(0)))
                    && versionsOf(p).map(v -> v.contains(to)).orElse(false)) {
                together.add(p);
            }
        }
        boolean published = vulnerable.stream().allMatch(p -> versionsOf(p).isPresent());
        return List.of(toUpgrade(together, to, published, all, dependencies));
    }

    /**
     * The lowest published version, from the fix up, that has no advisories which a higher version of the same major
     * version fixes. Null if there is no such version for all of the packages.
     */
    private String cleanestVersion(List<MavenPackage> packages, String fix) {
        String to = publishedFrom(packages, fix);
        for (int step = 0; to != null && step < MOST_STEPS; step++) {
            String current = to;
            Optional<String> next = packages.stream().map(p -> p.at(current))
                    .flatMap(p -> advisoriesFor(p).orElse(List.of()).stream().map(a -> FixedVersion.in(a, p)))
                    .filter(Objects::nonNull).filter(v -> major(v).equals(major(current)))
                    .max(UpgradePlanner::compare);
            String higher = next.map(v -> publishedFrom(packages, v)).orElse(null);
            if (higher == null) {
                break;
            }
            to = higher;
        }
        return to;
    }

    /**
     * The lowest version from the given one up, in its major version, that all the packages were published in. Null if
     * there is none of the variant in use: an advisory may only name another one.
     */
    private String publishedFrom(List<MavenPackage> packages, String lowest) {
        List<List<String>> known = packages.stream().map(this::versionsOf).flatMap(Optional::stream).toList();
        String inUse = packages.get(0).version();
        if (known.isEmpty()) {
            return isVariantFor(inUse, lowest) ? lowest : null;
        }
        return known.get(0).stream()
                .filter(v -> major(v).equals(major(lowest)) && compare(v, lowest) >= 0)
                .filter(v -> v.equals(lowest) || !isPreRelease(v)).filter(v -> isVariantFor(inUse, v))
                .filter(v -> known.stream().allMatch(list -> list.contains(v)))
                .min(UpgradePlanner::compare).orElse(null);
    }

    private Upgrade toUpgrade(List<MavenPackage> packages, String to, boolean published, List<Finding> all,
            Dependencies dependencies) {
        Set<String> declaredNames = dependencies.declared();
        BuildTool tool = dependencies.buildTool();
        List<Finding> concerned = all.stream().filter(f -> packages.contains(f.dependency())).toList();
        Map<MavenPackage, List<String>> left = new LinkedHashMap<>();
        concerned.stream().map(Finding::dependency).distinct().forEach(p -> advisoriesFor(p.at(to)).ifPresent(
                found -> left.put(p, found.stream().map(a -> a.path("id").asText()).toList())));
        boolean allChecked = concerned.stream().allMatch(f -> left.containsKey(f.dependency()));
        List<Integer> fixes = concerned.stream()
                .filter(f -> left.containsKey(f.dependency())
                        ? !left.get(f.dependency()).contains(f.id())
                        : f.fixedVersion() != null && compare(f.fixedVersion(), to) <= 0)
                .map(f -> f.priority().rank()).toList();
        String from = packages.get(0).version();
        Boolean declared = declaredNames == null ? null
                : packages.stream().anyMatch(p -> declaredNames.contains(p.name()));
        return new Upgrade(0, null, packages.stream().map(MavenPackage::name).toList(), from, to, published ? true : null,
                !major(from).equals(major(to)), declared, fixes,
                allChecked ? left.values().stream().flatMap(Collection::stream).distinct().toList() : null,
                Instructions.how(packages, declared, to, published, tool),
                tool == BuildTool.GRADLE ? null : Instructions.maven(packages, to),
                tool == BuildTool.MAVEN ? null : Instructions.gradle(packages, to), null);
    }

    /** Empty if OSV could not be asked. */
    private Optional<List<JsonNode>> advisoriesFor(MavenPackage p) {
        return advisories.computeIfAbsent(p, key -> ask(() -> osv.advisoriesFor(key)));
    }

    /** Empty if deps.dev could not be asked or does not know the package. */
    private Optional<List<String>> versionsOf(MavenPackage p) {
        return versions.computeIfAbsent(p.name(), key -> ask(() -> depsDev.versionsOf(key)));
    }

    private static <T> Optional<T> ask(Supplier<T> lookup) {
        try {
            return Optional.ofNullable(lookup.get());
        } catch (LookupException e) {
            return Optional.empty();
        }
    }

    /**
     * Libraries with the same group and version are released together, and mixing their versions can break them.
     * Apache Commons is the exception: its libraries share a group but not their releases.
     */
    private static String family(MavenPackage p) {
        return p.group().equals("org.apache.commons") ? p.name() + " " + p.version() : p.group() + " " + p.version();
    }

    static boolean isPreRelease(String version) {
        return PRE_RELEASE.matcher(VARIANT.matcher(version).replaceFirst("")).matches();
    }

    /** Whether a version can replace the one in use. The applications are for servers, so Android is never a guess. */
    private static boolean isVariantFor(String inUse, String version) {
        String variant = variantOf(version);
        String wanted = variantOf(inUse);
        return variant == null || (wanted == null ? !variant.equals("android") : variant.equals(wanted));
    }

    /** Null if a version is for any Java. */
    private static String variantOf(String version) {
        Matcher variant = VARIANT.matcher(version);
        return variant.find() ? variant.group(1).toLowerCase() : null;
    }

    private static String highestFix(List<Finding> findings) {
        return findings.stream().map(Finding::fixedVersion).max(UpgradePlanner::compare).orElseThrow();
    }

    private static int compare(String version, String other) {
        return new ComparableVersion(version).compareTo(new ComparableVersion(other));
    }

    private static String major(String version) {
        return version.split("[.-]", 2)[0];
    }
}
