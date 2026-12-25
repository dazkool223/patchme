package vulntool.engine;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.util.List;

/**
 * A change in a library that the application's own code does not survive.
 *
 * @param change what changed, in a few words
 * @param method null if the class as a whole is affected
 * @param line in the source file, or null if that is not known
 * @param before the signature in use, or null if it did not exist
 * @param after signatures in the new version that may replace it. Empty if it is gone
 */
@JsonPropertyOrder({"change", "class", "method", "line", "before", "after"})
record BreakingChange(String change, @JsonProperty("class") String className, String method, Integer line,
        String before, List<String> after) {
}
