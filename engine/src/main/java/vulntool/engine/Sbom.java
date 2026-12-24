package vulntool.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads the dependencies a CycloneDX JSON SBOM lists. */
final class Sbom {
    private static final Pattern MAVEN_PURL = Pattern.compile("pkg:maven/([^/@?#]+)/([^/@?#]+)@([^?#]+).*");

    private final Set<MavenPackage> packages = new LinkedHashSet<>();
    private final Set<Gap> gaps = new LinkedHashSet<>();

    private Sbom() {
    }

    static Dependencies read(Path file) {
        try {
            return parse(Files.readAllBytes(file), file.toString());
        } catch (IOException e) {
            throw new AnalysisException("Could not read " + file, e);
        }
    }

    /** @param name what to call the SBOM in an error message */
    static Dependencies parse(byte[] content, String name) {
        JsonNode bom;
        try {
            bom = new ObjectMapper().readTree(content);
        } catch (IOException e) {
            throw notAnSbom(name, e);
        }
        if (!"CycloneDX".equals(bom.path("bomFormat").asText())) {
            throw notAnSbom(name, null);
        }
        Sbom sbom = new Sbom();
        sbom.collect(bom.path("components"));
        return new Dependencies(sbom.packages, sbom.gaps);
    }

    private void collect(JsonNode components) {
        for (JsonNode component : components) {
            String purl = component.path("purl").asText();
            Matcher maven = MAVEN_PURL.matcher(purl);
            if (maven.matches()) {
                packages.add(new MavenPackage(decode(maven.group(1)), decode(maven.group(2)), decode(maven.group(3))));
            } else {
                gaps.add(gapFor(component, purl));
            }
            collect(component.path("components"));
        }
    }

    private static Gap gapFor(JsonNode component, String purl) {
        String group = component.path("group").asText();
        String name = (group.isEmpty() ? "" : group + ":") + component.path("name").asText();
        String reason;
        if (purl.isEmpty()) {
            reason = "No package URL in the SBOM";
        } else if (!purl.startsWith("pkg:maven/")) {
            reason = "Not a Maven package";
        } else if (!purl.contains("@")) {
            reason = "No version in the SBOM";
        } else {
            reason = "Could not read the package URL " + purl;
        }
        return Gap.ofPackage(name, component.path("version").asText(null), reason);
    }

    private static String decode(String purlPart) {
        // URLDecoder is for forms, where a plus means a space. In a purl it is a plus.
        return URLDecoder.decode(purlPart.replace("+", "%2B"), StandardCharsets.UTF_8);
    }

    private static AnalysisException notAnSbom(String name, Throwable cause) {
        return new AnalysisException(name + " is not a CycloneDX JSON SBOM", cause);
    }
}
