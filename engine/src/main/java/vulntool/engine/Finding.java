package vulntool.engine;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/** One vulnerability in one dependency version. A null fixedVersion means the advisory lists no fix. */
record Finding(
        String id,
        List<String> aliases,
        @JsonProperty("package") String packageName,
        String version,
        String fixedVersion,
        String summary) {
}
