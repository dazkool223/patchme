package vulntool.engine;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Whether an Endpoint of the application reaches a Vulnerable method of a Finding. Never says "safe".
 *
 * @param endpoint where the Call path starts, or null if there is none
 * @param exposure whether that Endpoint can be used without signing in
 * @param exposureReason the security rule that says so, or why it is not known
 * @param callPath from the Endpoint's method to a Vulnerable method, or null if there is none
 * @param reason why there is no Call path, or null if there is one
 * @param vulnerableMethods that were looked for, or null if they are not known
 * @param methodsFrom where those come from
 * @param approximate true if some of those may have nothing to do with the vulnerability
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
record Reachability(Verdict verdict, String endpoint, Exposure.Level exposure, String exposureReason,
        List<String> callPath, String reason,
        List<String> vulnerableMethods, VulnerableMethods.From methodsFrom, Boolean approximate) {
    enum Verdict {
        @JsonProperty("Reachable") REACHABLE,
        @JsonProperty("No path found") NO_PATH_FOUND,
        @JsonProperty("Unknown") UNKNOWN
    }

    static Reachability reachable(String endpoint, Exposure exposure, List<String> callPath) {
        return new Reachability(Verdict.REACHABLE, endpoint, exposure.level(), exposure.reason(), callPath, null, null, null, null);
    }

    static Reachability noPathFound(String reason) {
        return new Reachability(Verdict.NO_PATH_FOUND, null, null, null, null, reason, null, null, null);
    }

    static Reachability unknown(String reason) {
        return new Reachability(Verdict.UNKNOWN, null, null, null, null, reason, null, null, null);
    }

    Reachability of(VulnerableMethods methods) {
        return new Reachability(verdict, endpoint, exposure, exposureReason, callPath, reason,
                methods.methods().stream().map(VulnerableMethod::toString).toList(), methods.from(),
                methods.from() == VulnerableMethods.From.COMPARISON);
    }
}
