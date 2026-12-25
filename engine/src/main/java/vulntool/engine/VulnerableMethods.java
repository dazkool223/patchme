package vulntool.engine;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * The Vulnerable methods of a Finding, or why they are not known.
 *
 * @param from null if they are not known
 * @param missing null if they are known
 */
record VulnerableMethods(From from, SortedSet<VulnerableMethod> methods, String missing) {
    enum From {
        @JsonProperty("Checked by hand") HAND,
        @JsonProperty("Fix commit") COMMIT,
        /** Also finds changes that have nothing to do with the vulnerability. */
        @JsonProperty("Version comparison") COMPARISON
    }

    private static final Map<String, VulnerableMethod> CHECKED_BY_HAND = Map.of(
            // Everything that looks up scripts, DNS names and URLs by default gets its lookups from here.
            "CVE-2022-42889",
            new VulnerableMethod("org.apache.commons.text.lookup.StringLookupFactory", "interpolatorStringLookup"));

    static VulnerableMethods missing(String reason) {
        return new VulnerableMethods(null, new TreeSet<>(), reason);
    }

    /** Null if there are none. */
    static VulnerableMethods checkedByHand(List<String> ids) {
        return ids.stream().map(CHECKED_BY_HAND::get).filter(Objects::nonNull).findFirst()
                .map(method -> new VulnerableMethods(From.HAND, new TreeSet<>(List.of(method)), null)).orElse(null);
    }
}
