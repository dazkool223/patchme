package vulntool.engine;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Whether an Endpoint of the application reaches the Vulnerable method of a Finding. Never says "safe".
 *
 * @param endpoint where the Call path starts, or null if there is none
 * @param callPath from the Endpoint's method to the Vulnerable method, or null if there is none
 * @param reason why there is no Call path, or null if there is one
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
record Reachability(Verdict verdict, String endpoint, List<String> callPath, String reason) {
    enum Verdict {
        @JsonProperty("Reachable") REACHABLE,
        @JsonProperty("No path found") NO_PATH_FOUND,
        @JsonProperty("Unknown") UNKNOWN
    }

    static Reachability reachable(String endpoint, List<String> callPath) {
        return new Reachability(Verdict.REACHABLE, endpoint, callPath, null);
    }

    static Reachability noPathFound(String reason) {
        return new Reachability(Verdict.NO_PATH_FOUND, null, null, reason);
    }

    static Reachability unknown(String reason) {
        return new Reachability(Verdict.UNKNOWN, null, null, reason);
    }
}
