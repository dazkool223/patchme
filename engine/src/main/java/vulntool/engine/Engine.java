package vulntool.engine;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.maven.artifact.versioning.ComparableVersion;
import vulntool.engine.JsonHttp.LookupException;

/** Takes an artifact and returns a JSON report. */
public class Engine {
    private final DataSources sources;
    private final Limits limits;

    public Engine(DataSources sources) {
        this(sources, Limits.DEFAULT);
    }

    Engine(DataSources sources, Limits limits) {
        this.sources = sources;
        this.limits = limits;
    }

    /**
     * Findings come most urgent first. Anything that could not be checked is listed under notChecked,
     * and warnings says what failed lookups mean for the report.
     *
     * @param file a Spring Boot JAR or WAR, or a CycloneDX JSON SBOM
     * @throws AnalysisException if the file cannot be read or is not safe to read
     */
    public String analyze(Path file) {
        DepsDevClient depsDev = new DepsDevClient(sources.depsDev());
        Dependencies dependencies = Jar.looksLikeOne(file)
                ? Jar.read(file, depsDev, limits)
                : Sbom.read(file);
        List<Gap> gaps = new ArrayList<>(dependencies.gaps());
        List<String> checked = new ArrayList<>();
        List<Match> matches = new ArrayList<>();
        OsvClient osv = new OsvClient(sources.osv());
        for (Lookup lookup : Parallel.map(dependencies.packages(), dependency -> lookUp(osv, dependency))) {
            MavenPackage dependency = lookup.dependency();
            if (lookup.failure() != null) {
                gaps.add(Gap.ofFailedLookup(dependency.name(), dependency.version(), lookup.failure()));
            } else {
                checked.add(dependency.name() + ":" + dependency.version());
                lookup.advisories().forEach(advisory -> matches.add(new Match(dependency, advisory)));
            }
        }
        List<String> cves = matches.stream().flatMap(match -> match.cves().stream()).distinct().toList();
        Threats threats = Threats.lookUp(sources, cves, gaps);
        List<Finding> findings = rank(matches, threats);
        List<Upgrade> upgrades = new UpgradePlanner(osv, depsDev).plan(findings, dependencies);
        findings = withReachability(findings, file);
        return toJson(new Report(
                warnings(gaps, checked.size()), pointToUpgrades(findings, upgrades), upgrades, gaps, checked));
    }

    /** Without these, a report made without a connection would look like one of a project without vulnerabilities. */
    private static List<String> warnings(List<Gap> gaps, int checked) {
        List<String> warnings = new ArrayList<>();
        List<Gap> packages = gaps.stream().filter(g -> g.lookupFailed() && g.type().equals("package")).toList();
        if (!packages.isEmpty()) {
            warnings.add(packages.size() + " of " + (packages.size() + checked)
                    + " dependencies were not checked, so vulnerabilities may be missing: "
                    + String.join("; ", packages.stream().map(Gap::reason).distinct().toList()));
        }
        gaps.stream().filter(g -> g.type().equals("source")).forEach(g -> warnings.add(
                g.name() + " was not checked, so the order of the findings may be wrong: " + g.reason()));
        return warnings;
    }

    private static Lookup lookUp(OsvClient osv, MavenPackage dependency) {
        try {
            return new Lookup(dependency, osv.advisoriesFor(dependency), null);
        } catch (LookupException e) {
            return new Lookup(dependency, List.of(), e.getMessage());
        }
    }

    private static List<Finding> rank(List<Match> matches, Threats threats) {
        List<Finding> findings = matches.stream()
                .map(match -> match.toFinding(threats))
                .sorted(Comparator.comparing(Finding::priority, Priority.MOST_URGENT_FIRST))
                .toList();
        List<Finding> ranked = new ArrayList<>();
        for (Finding finding : findings) {
            ranked.add(finding.withRank(ranked.size() + 1));
        }
        return ranked;
    }

    /** Last, because it needs the most memory, and only for methods that are known. */
    private List<Finding> withReachability(List<Finding> findings, Path file) {
        if (!Jar.looksLikeOne(file)) {
            return findings.stream()
                    .map(f -> f.withReachability(Reachability.unknown("Needs the built JAR, not an SBOM"))).toList();
        }
        Set<VulnerableMethod> targets = findings.stream().map(Finding::vulnerableMethod).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<VulnerableMethod, Reachability> found = CallPaths.find(file, limits, targets);
        return findings.stream().map(f -> f.withReachability(f.vulnerableMethod() == null
                ? Reachability.unknown("The vulnerable method is not known") : found.get(f.vulnerableMethod()))).toList();
    }

    /** Of the upgrades that fix a Finding, the one to the lowest version. */
    private static List<Finding> pointToUpgrades(List<Finding> findings, List<Upgrade> upgrades) {
        return findings.stream().map(finding -> finding.withUpgrade(upgrades.stream()
                .filter(upgrade -> upgrade.packages().contains(finding.packageName())
                        && upgrade.from().equals(finding.version())
                        && upgrade.fixes().contains(finding.priority().rank()))
                .min(Comparator.comparing(upgrade -> new ComparableVersion(upgrade.to())))
                .map(Upgrade::id).orElse(null))).toList();
    }

    private static String toJson(Report report) {
        try {
            return new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(report);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** An advisory that applies to a dependency. */
    private record Match(MavenPackage dependency, JsonNode advisory) {
        List<String> cves() {
            List<String> ids = aliases();
            ids.add(0, id());
            return ids.stream().filter(id -> id.startsWith("CVE-")).toList();
        }

        Finding toFinding(Threats threats) {
            String severity = advisory.at("/database_specific/severity").asText(null);
            return new Finding(
                    Priority.of(cves(), severity, threats),
                    id(),
                    aliases(),
                    dependency,
                    FixedVersion.in(advisory, dependency),
                    null,
                    null,
                    advisory.path("summary").asText());
        }

        private String id() {
            return advisory.path("id").asText();
        }

        private List<String> aliases() {
            List<String> aliases = new ArrayList<>();
            advisory.path("aliases").forEach(alias -> aliases.add(alias.asText()));
            return aliases;
        }
    }

    /** What OSV said about a dependency, or why it could not be asked. */
    private record Lookup(MavenPackage dependency, List<JsonNode> advisories, String failure) {
    }

    private record Report(
            List<String> warnings, List<Finding> findings, List<Upgrade> upgrades, List<Gap> notChecked,
            List<String> checked) {
    }
}
