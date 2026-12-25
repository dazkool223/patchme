package vulntool.engine;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.List;

/**
 * One vulnerability in one dependency version.
 *
 * @param fixedVersion null if the advisory lists no fix
 * @param upgrade id of the upgrade that fixes it, or null if there is none
 */
@JsonPropertyOrder({"priority", "id", "aliases", "package", "version", "fixedVersion", "upgrade", "summary"})
record Finding(
        Priority priority,
        String id,
        List<String> aliases,
        @JsonIgnore MavenPackage dependency,
        String fixedVersion,
        Integer upgrade,
        String summary) {
    @JsonProperty("package")
    String packageName() {
        return dependency.name();
    }

    @JsonProperty
    String version() {
        return dependency.version();
    }

    Finding withRank(int rank) {
        return new Finding(priority.withRank(rank), id, aliases, dependency, fixedVersion, upgrade, summary);
    }

    Finding withUpgrade(Integer upgradeId) {
        return new Finding(priority, id, aliases, dependency, fixedVersion, upgradeId, summary);
    }
}
