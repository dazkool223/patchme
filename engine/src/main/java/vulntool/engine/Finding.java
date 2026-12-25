package vulntool.engine;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.List;
import java.util.stream.Stream;

/**
 * One vulnerability in one dependency version.
 *
 * @param fixedVersion null if the advisory lists no fix
 * @param upgrade id of the upgrade that fixes it, or null if there is none
 * @param reachability null until it has been looked for
 * @param fixCommits paths of commits on GitHub, such as /owner/repository/commit/abc
 */
@JsonPropertyOrder({"priority", "id", "aliases", "package", "version", "fixedVersion", "upgrade", "reachability", "summary"})
record Finding(
        Priority priority,
        String id,
        List<String> aliases,
        @JsonIgnore MavenPackage dependency,
        String fixedVersion,
        Integer upgrade,
        Reachability reachability,
        @JsonIgnore List<String> fixCommits,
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
        return new Finding(priority.withRank(rank), id, aliases, dependency, fixedVersion, upgrade, reachability, fixCommits, summary);
    }

    Finding withUpgrade(Integer upgradeId) {
        return new Finding(priority, id, aliases, dependency, fixedVersion, upgradeId, reachability, fixCommits, summary);
    }

    Finding withReachability(Reachability found) {
        return new Finding(priority, id, aliases, dependency, fixedVersion, upgrade, found, fixCommits, summary);
    }

    List<String> ids() {
        return Stream.concat(Stream.of(id), aliases.stream()).toList();
    }
}
