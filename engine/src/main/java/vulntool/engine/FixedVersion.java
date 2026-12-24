package vulntool.engine;

import com.fasterxml.jackson.databind.JsonNode;
import org.apache.maven.artifact.versioning.ComparableVersion;

/** Finds the fixed version an advisory gives for the version in use. */
final class FixedVersion {
    private FixedVersion() {
    }

    /**
     * The lowest fixed version above the one in use. An advisory can have a range per release line, so this is the
     * fix for the line in use, or for the next line up if that one was never fixed. Returns null when there is none.
     */
    static String in(JsonNode advisory, MavenPackage dependency) {
        ComparableVersion lowest = null;
        ComparableVersion current = new ComparableVersion(dependency.version());
        for (JsonNode affected : advisory.path("affected")) {
            if (!isFor(dependency, affected.path("package"))) {
                continue;
            }
            for (JsonNode range : affected.path("ranges")) {
                if (!"ECOSYSTEM".equals(range.path("type").asText())) {
                    continue;
                }
                for (JsonNode event : range.path("events")) {
                    if (!event.has("fixed")) {
                        continue;
                    }
                    ComparableVersion fixed = new ComparableVersion(event.path("fixed").asText());
                    if (fixed.compareTo(current) > 0 && (lowest == null || fixed.compareTo(lowest) < 0)) {
                        lowest = fixed;
                    }
                }
            }
        }
        return lowest == null ? null : lowest.toString();
    }

    private static boolean isFor(MavenPackage dependency, JsonNode affectedPackage) {
        return "Maven".equals(affectedPackage.path("ecosystem").asText())
                && dependency.name().equals(affectedPackage.path("name").asText());
    }
}
