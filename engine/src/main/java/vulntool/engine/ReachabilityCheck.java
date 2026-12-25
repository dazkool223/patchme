package vulntool.engine;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Gives every Finding a Reachability verdict. */
final class ReachabilityCheck {
    private ReachabilityCheck() {
    }

    /** @throws AnalysisException if the file is not safe to read */
    static List<Finding> addTo(List<Finding> findings, Path file, DataSources sources, DepsDevClient depsDev,
            Limits limits, boolean handChecked) {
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
            MethodLookup lookup = new MethodLookup(sources, depsDev, code, limits, handChecked);
            List<VulnerableMethods> methods = Parallel.map(findings, lookup::of);
            Map<Set<VulnerableMethod>, Reachability> verdicts = paths.find(methods.stream()
                    .filter(m -> m.missing() == null).map(VulnerableMethods::methods).collect(Collectors.toSet()));
            List<Finding> checked = new ArrayList<>();
            for (int i = 0; i < findings.size(); i++) {
                VulnerableMethods known = methods.get(i);
                checked.add(findings.get(i).withReachability(known.missing() != null
                        ? Reachability.unknown(known.missing()) : verdicts.get(known.methods()).of(known)));
            }
            return checked;
        } catch (AnalysisException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            return all(findings, "The code could not be read: " + e.getMessage());
        }
    }

    private static List<Finding> all(List<Finding> findings, String reason) {
        return findings.stream().map(f -> f.withReachability(Reachability.unknown(reason))).toList();
    }
}
