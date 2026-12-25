package vulntool.engine;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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
        return analyze(file, true);
    }

    /** @param handChecked whether to use the vulnerable methods that were checked by hand */
    public String analyze(Path file, boolean handChecked) {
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
        MavenCentral mavenCentral = new MavenCentral(sources.mavenCentral());
        upgrades = UpgradeCheck.addTo(upgrades, dependencies.packages(), file, mavenCentral, limits);
        // Last, because it needs the most memory.
        findings = ReachabilityCheck.addTo(findings, file, sources, mavenCentral, depsDev, limits, handChecked);
        return toJson(new Report(
                warnings(gaps, checked.size()), pointToUpgrades(findings, upgrades), upgrades,
                upgrades.isEmpty() ? null : CodeCheck.LIMITS, gaps, checked));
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
        private static final Pattern COMMIT =
                Pattern.compile("https://github\\.com(/[\\w.-]+/[\\w.-]+/commit/[0-9a-f]{7,40})");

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
                    fixCommits(),
                    advisory.path("summary").asText());
        }

        private List<String> fixCommits() {
            List<String> commits = new ArrayList<>();
            advisory.path("references").forEach(reference -> {
                Matcher commit = COMMIT.matcher(reference.path("url").asText());
                if (commit.lookingAt() && !commits.contains(commit.group(1))) {
                    commits.add(commit.group(1));
                }
            });
            return commits;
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
            List<String> warnings, List<Finding> findings, List<Upgrade> upgrades,
            @JsonInclude(JsonInclude.Include.NON_NULL) String upgradeCheckLimits, List<Gap> notChecked,
            List<String> checked) {
    }
}
