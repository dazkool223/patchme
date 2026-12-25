package vulntool.engine;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import org.apache.maven.artifact.versioning.ComparableVersion;
import vulntool.engine.JsonHttp.LookupException;

/**
 * Finds the Vulnerable methods of a Finding, from the most to the least exact source: methods checked by hand, then the
 * commits that the advisory links to, and then a comparison of the fixed version with the one before it. Advisories for
 * Maven packages do not list methods themselves: none of 205 did in Dec 2026.
 */
final class MethodLookup {
    /** With more, the fix came with other changes, and it is a guess which one matters. */
    static final int MOST_METHODS = 50;
    private static final int MOST_COMMITS = 5;

    private final JsonHttp github = new JsonHttp("GitHub");
    private final JsonHttp mavenCentral = new JsonHttp("Maven Central");
    private final DataSources sources;
    private final DepsDevClient depsDev;
    private final AppCode code;
    private final Limits limits;
    private final boolean handChecked;
    private final Map<MavenPackage, Set<VulnerableMethod>> comparisons = new ConcurrentHashMap<>();

    MethodLookup(DataSources sources, DepsDevClient depsDev, AppCode code, Limits limits, boolean handChecked) {
        this.sources = sources;
        this.depsDev = depsDev;
        this.code = code;
        this.limits = limits;
        this.handChecked = handChecked;
    }

    VulnerableMethods of(Finding finding) {
        VulnerableMethods byHand = handChecked ? VulnerableMethods.checkedByHand(finding.ids()) : null;
        if (byHand != null) {
            return byHand;
        }
        String failure = null;
        boolean tooMany = false;
        try {
            SortedSet<VulnerableMethod> methods = code.find(changesIn(finding.fixCommits()), finding.dependency());
            if (!methods.isEmpty() && methods.size() <= MOST_METHODS) {
                return new VulnerableMethods(VulnerableMethods.From.COMMIT, methods, null);
            }
            tooMany = !methods.isEmpty();
        } catch (LookupException e) {
            failure = e.getMessage();
        }
        if (finding.fixedVersion() != null) {
            try {
                SortedSet<VulnerableMethod> methods = changedInFixedVersion(finding);
                if (!methods.isEmpty() && methods.size() <= MOST_METHODS) {
                    return new VulnerableMethods(VulnerableMethods.From.COMPARISON, methods, null);
                }
                tooMany |= !methods.isEmpty();
            } catch (LookupException e) {
                failure = failure == null ? e.getMessage() : failure;
            }
        }
        return VulnerableMethods.missing(failure != null ? "The vulnerable method could not be looked up: " + failure
                : tooMany ? "The fix changed too many methods to tell which one is vulnerable"
                : "The vulnerable method is not known");
    }

    /**
     * Everything in the library that the fixed version changed, however much. Empty if the versions cannot be compared.
     *
     * @throws LookupException if they cannot be downloaded
     */
    SortedSet<VulnerableMethod> changedInFixedVersion(Finding finding) {
        return finding.fixedVersion() == null ? new TreeSet<>() : code.find(comparisons.computeIfAbsent(
                finding.dependency().at(finding.fixedVersion()), fixed -> compare(finding.dependency(), fixed)));
    }

    private Set<FixCommit.Change> changesIn(List<String> commits) {
        Set<FixCommit.Change> changes = new HashSet<>();
        for (String commit : commits.subList(0, Math.min(MOST_COMMITS, commits.size()))) {
            byte[] diff = github.download(URI.create(sources.github() + commit + ".diff"));
            if (diff != null) {
                changes.addAll(FixCommit.changesIn(new String(diff, StandardCharsets.UTF_8)));
            }
        }
        return changes;
    }

    /** Empty if one of the versions is not on Maven Central or cannot be read. */
    private Set<VulnerableMethod> compare(MavenPackage inUse, MavenPackage fixed) {
        List<String> versions = Optional.ofNullable(depsDev.versionsOf(fixed.name())).orElse(List.of());
        ComparableVersion fix = new ComparableVersion(fixed.version());
        String before = versions.stream().filter(v -> !UpgradePlanner.isPreRelease(v))
                .map(ComparableVersion::new).filter(v -> v.compareTo(fix) < 0)
                .max(ComparableVersion::compareTo).map(ComparableVersion::toString).orElse(inUse.version());
        byte[] old = jarOf(fixed.at(before));
        byte[] latest = old == null ? null : jarOf(fixed);
        try {
            return latest == null ? Set.of() : VersionComparison.changed(old, latest, limits);
        } catch (IOException | IllegalArgumentException e) {
            return Set.of();
        }
    }

    private byte[] jarOf(MavenPackage library) {
        return mavenCentral.download(URI.create(sources.mavenCentral() + "/" + library.group().replace('.', '/') + "/"
                + library.artifact() + "/" + library.version() + "/" + library.artifact() + "-" + library.version() + ".jar"));
    }
}
