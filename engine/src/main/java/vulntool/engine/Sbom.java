package vulntool.engine;

import com.fasterxml.jackson.core.JsonProcessingException;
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

/**
 * What a CycloneDX JSON SBOM lists.
 *
 * @param packages the Maven packages to check
 * @param gaps the components that cannot be checked
 */
record Sbom(Set<MavenPackage> packages, Set<Gap> gaps) {
    private static final Pattern MAVEN_PURL = Pattern.compile("pkg:maven/([^/@?#]+)/([^/@?#]+)@([^?#]+).*");

    static Sbom read(Path file) {
        JsonNode bom = parse(file);
        if (!"CycloneDX".equals(bom.path("bomFormat").asText())) {
            throw notAnSbom(file, null);
        }
        Sbom sbom = new Sbom(new LinkedHashSet<>(), new LinkedHashSet<>());
        sbom.collect(bom.path("components"));
        return sbom;
    }

    private static JsonNode parse(Path file) {
        try {
            return new ObjectMapper().readTree(Files.readAllBytes(file));
        } catch (JsonProcessingException e) {
            throw notAnSbom(file, e);
        } catch (IOException e) {
            throw new AnalysisException("Could not read " + file, e);
        }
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

    private static AnalysisException notAnSbom(Path file, Throwable cause) {
        return new AnalysisException(file + " is not a CycloneDX JSON SBOM", cause);
    }
}
