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

/** Reads the Maven packages out of a CycloneDX JSON SBOM. */
final class Sbom {
    private static final Pattern MAVEN_PURL = Pattern.compile("pkg:maven/([^/@?#]+)/([^/@?#]+)@([^?#]+).*");

    private Sbom() {
    }

    static Set<MavenPackage> readPackages(Path file) {
        JsonNode bom = parse(file);
        if (!"CycloneDX".equals(bom.path("bomFormat").asText())) {
            throw notAnSbom(file, null);
        }
        Set<MavenPackage> packages = new LinkedHashSet<>();
        collect(bom.path("components"), packages);
        return packages;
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

    // TODO ticket 02: report components skipped here as not checked.
    private static void collect(JsonNode components, Set<MavenPackage> packages) {
        for (JsonNode component : components) {
            Matcher purl = MAVEN_PURL.matcher(component.path("purl").asText());
            if (purl.matches()) {
                packages.add(new MavenPackage(decode(purl.group(1)), decode(purl.group(2)), decode(purl.group(3))));
            }
            collect(component.path("components"), packages);
        }
    }

    private static String decode(String purlPart) {
        // URLDecoder is for forms, where a plus means a space. In a purl it is a plus.
        return URLDecoder.decode(purlPart.replace("+", "%2B"), StandardCharsets.UTF_8);
    }

    private static AnalysisException notAnSbom(Path file, Throwable cause) {
        return new AnalysisException(file + " is not a CycloneDX JSON SBOM", cause);
    }
}
