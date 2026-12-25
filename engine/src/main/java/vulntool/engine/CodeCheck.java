package vulntool.engine;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

/**
 * Whether the application's own code still fits a library after an Upgrade.
 *
 * @param reason what could not be checked, or null if everything was
 */
record CodeCheck(Result result, String reason, List<BreakingChange> breakingChanges) {
    static final String LIMITS = "Only the application's own use of a library is checked: names, types and checked "
            + "exceptions. Changes in behaviour are not detected, and neither are changed generic types, calls through "
            + "reflection, or problems between libraries. Run your tests after every upgrade.";

    enum Result {
        @JsonProperty("Breaking changes found") FOUND,
        @JsonProperty("No breaking changes found") NONE_FOUND,
        @JsonProperty("Unknown") UNKNOWN
    }

    /** @param notChecked empty if everything was checked */
    static CodeCheck of(List<BreakingChange> changes, List<String> notChecked) {
        return new CodeCheck(!changes.isEmpty() ? Result.FOUND : notChecked.isEmpty() ? Result.NONE_FOUND : Result.UNKNOWN,
                notChecked.isEmpty() ? null : String.join("; ", notChecked), changes);
    }

    static CodeCheck unknown(String reason) {
        return of(List.of(), List.of(reason));
    }
}
