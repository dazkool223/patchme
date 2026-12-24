package vulntool.engine;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import vulntool.engine.JsonHttp.LookupException;

/** Takes an artifact and returns a JSON report. */
public class Engine {
    private final DataSources sources;

    public Engine(DataSources sources) {
        this.sources = sources;
    }

    /**
     * Findings come most urgent first. Anything that could not be checked is listed under notChecked.
     *
     * @param file a CycloneDX JSON SBOM
     * @throws AnalysisException if the SBOM cannot be read
     */
    public String analyze(Path file) {
        Sbom sbom = Sbom.read(file);
        List<Gap> gaps = new ArrayList<>(sbom.gaps());
        List<Match> matches = findAdvisories(sbom, gaps);
        List<String> cves = matches.stream().flatMap(match -> match.cves().stream()).distinct().toList();
        Threats threats = Threats.lookUp(sources, cves, gaps);
        return toJson(new Report(rank(matches, threats), gaps));
    }

    private List<Match> findAdvisories(Sbom sbom, List<Gap> gaps) {
        OsvClient osv = new OsvClient(sources.osv());
        List<Match> matches = new ArrayList<>();
        LookupException unreachable = null;
        for (MavenPackage dependency : sbom.packages()) {
            try {
                if (unreachable != null) {
                    throw unreachable;
                }
                osv.advisoriesFor(dependency).forEach(advisory -> matches.add(new Match(dependency, advisory)));
            } catch (LookupException e) {
                gaps.add(Gap.ofPackage(dependency.name(), dependency.version(), e.getMessage()));
                if (e.unreachable()) {
                    unreachable = e;
                }
            }
        }
        return matches;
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
                    dependency.name(),
                    dependency.version(),
                    FixedVersion.in(advisory, dependency),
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

    private record Report(List<Finding> findings, List<Gap> notChecked) {
    }
}
