package vulntool.engine;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The library method that a vulnerability depends on. */
record VulnerableMethod(String className, String name) {
    /** Checked by hand. */
    private static final Map<String, VulnerableMethod> BY_CVE = Map.of(
            // Everything that looks up scripts, DNS names and URLs by default gets its lookups from here.
            "CVE-2022-42889",
            new VulnerableMethod("org.apache.commons.text.lookup.StringLookupFactory", "interpolatorStringLookup"));

    /** Null if it is not known. */
    static VulnerableMethod of(List<String> cves) {
        return cves.stream().map(BY_CVE::get).filter(Objects::nonNull).findFirst().orElse(null);
    }
}
