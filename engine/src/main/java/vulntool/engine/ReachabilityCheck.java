package vulntool.engine;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import vulntool.engine.Reachability.Verdict;

/** Gives every Finding a Reachability verdict. */
final class ReachabilityCheck {
    private ReachabilityCheck() {
    }

    /** @throws AnalysisException if the file is not safe to read */
    static List<Finding> addTo(List<Finding> findings, Path file, DataSources sources,
            MavenCentral mavenCentral, DepsDevClient depsDev, Limits limits, boolean handChecked) {
        if (findings.isEmpty()) {
            return findings;
        }
        if (!Jar.looksLikeOne(file)) {
            return all(findings, "Needs the built JAR, not an SBOM");
        }
        try (AppCode code = AppCode.open(file, limits)) {
            if (code.classes() == null) {
                return all(findings, "Not a Spring Boot JAR with classes of its own");
            }
            CallPaths paths = CallPaths.load(code);
            if (!paths.hasEndpoints()) {
                return all(findings, "No Spring endpoints were found in the application");
            }
            MethodLookup lookup = new MethodLookup(sources, mavenCentral, depsDev, code, limits, handChecked);
            List<VulnerableMethods> methods = Parallel.map(findings, lookup::of);
            Map<Set<VulnerableMethod>, Reachability> verdicts = paths.find(methods.stream()
                    .filter(m -> m.missing() == null).map(VulnerableMethods::methods).collect(Collectors.toSet()));
            Map<Finding, Set<VulnerableMethod>> toConfirm = new HashMap<>();
            for (int i = 0; i < findings.size(); i++) {
                VulnerableMethods known = methods.get(i);
                if (known.from() == VulnerableMethods.From.COMMIT
                        && verdicts.get(known.methods()).verdict() == Verdict.NO_PATH_FOUND) {
                    toConfirm.put(findings.get(i), Set.of());
                }
            }
            confirm(toConfirm, lookup);
            Map<Set<VulnerableMethod>, Reachability> confirmed = paths.find(toConfirm.values().stream()
                    .filter(changed -> !changed.isEmpty()).collect(Collectors.toSet()));
            List<Finding> checked = new ArrayList<>();
            for (int i = 0; i < findings.size(); i++) {
                VulnerableMethods known = methods.get(i);
                Set<VulnerableMethod> changed = toConfirm.get(findings.get(i));
                checked.add(findings.get(i).withReachability(known.missing() != null
                        ? Reachability.unknown(known.missing())
                        : (changed == null ? verdicts.get(known.methods())
                                : withoutPath(verdicts.get(known.methods()), confirmed.get(changed))).of(known)));
            }
            return checked;
        } catch (AnalysisException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            return all(findings, "The code could not be read: " + e.getMessage());
        }
    }

    /**
     * The commit that an advisory links to can be only a part of the fix. So a missing path only counts if no Endpoint
     * reaches anything else that the fixed version changed either.
     */
    private static void confirm(Map<Finding, Set<VulnerableMethod>> findings, MethodLookup lookup) {
        List<Finding> order = List.copyOf(findings.keySet());
        List<Set<VulnerableMethod>> changed = Parallel.map(order, finding -> {
            try {
                return lookup.changedInFixedVersion(finding);
            } catch (JsonHttp.LookupException e) {
                return Set.of();
            }
        });
        for (int i = 0; i < order.size(); i++) {
            findings.put(order.get(i), changed.get(i));
        }
    }

    /** @param changed the verdict for all that the fixed version changed, or null if that is not known */
    private static Reachability withoutPath(Reachability missing, Reachability changed) {
        String start = "No endpoint was seen to call what the fix commit changed, but ";
        if (changed == null) {
            return Reachability.unknown(
                    start + "the versions could not be compared to confirm that this is the whole fix");
        }
        return switch (changed.verdict()) {
            case NO_PATH_FOUND -> missing;
            case UNKNOWN -> changed;
            case REACHABLE -> Reachability.unknown(start + changed.endpoint() + " reaches "
                    + changed.callPath().get(changed.callPath().size() - 1) + ", which the fixed version also changed");
        };
    }

    private static List<Finding> all(List<Finding> findings, String reason) {
        return findings.stream().map(f -> f.withReachability(Reachability.unknown(reason))).toList();
    }
}
