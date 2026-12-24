package vulntool.engine;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/** One vulnerability in one dependency version. A null fixedVersion means the advisory lists no fix. */
record Finding(
        Priority priority,
        String id,
        List<String> aliases,
        @JsonProperty("package") String packageName,
        String version,
        String fixedVersion,
        String summary) {
    Finding withRank(int rank) {
        return new Finding(priority.withRank(rank), id, aliases, packageName, version, fixedVersion, summary);
    }
}
