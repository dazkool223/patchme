package vulntool.engine;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Takes an artifact and returns a JSON report. */
public class Engine {
    public static final URI OSV = URI.create("https://api.osv.dev");

    private final OsvClient osv;

    public Engine(URI osvBaseUrl) {
        this.osv = new OsvClient(osvBaseUrl);
    }

    /**
     * @param sbom a CycloneDX JSON SBOM
     * @throws AnalysisException if the SBOM cannot be read or OSV cannot be queried
     */
    public String analyze(Path sbom) {
        List<Finding> findings = new ArrayList<>();
        for (MavenPackage dependency : Sbom.readPackages(sbom)) {
            for (JsonNode advisory : osv.advisoriesFor(dependency)) {
                findings.add(toFinding(advisory, dependency));
            }
        }
        return toJson(new Report(findings));
    }

    private static Finding toFinding(JsonNode advisory, MavenPackage dependency) {
        List<String> aliases = new ArrayList<>();
        advisory.path("aliases").forEach(alias -> aliases.add(alias.asText()));
        return new Finding(
                advisory.path("id").asText(),
                aliases,
                dependency.name(),
                dependency.version(),
                FixedVersion.in(advisory, dependency),
                advisory.path("summary").asText());
    }

    private static String toJson(Report report) {
        try {
            return new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(report);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private record Report(List<Finding> findings) {
    }
}
