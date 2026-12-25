package vulntool.engine;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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

    /** Those of the benchmark. Checked against the fixes, and by running the applications of the benchmark. */
    private static final Map<String, Set<VulnerableMethod>> CHECKED_BY_HAND = Map.ofEntries(
            entry("CVE-2020-10683", "org.dom4j.io.SAXReader",
                    "read"),
            entry("CVE-2020-8908", "com.google.common.io.Files",
                    "createTempDir"),
            entry("CVE-2021-29425", "org.apache.commons.io.FilenameUtils",
                    "getPrefixLength"),
            entry("CVE-2022-1471", "org.yaml.snakeyaml.constructor.Constructor",
                    "getClassForName"),
            entry("CVE-2022-36033", "org.jsoup.safety.Safelist",
                    "isSafeAttribute"),
            // Everything that looks up scripts, DNS names and URLs by default gets its lookups from here.
            entry("CVE-2022-42889", "org.apache.commons.text.lookup.StringLookupFactory",
                    "interpolatorStringLookup"),
            entry("CVE-2022-45688", "org.json.XML",
                    "parse"),
            entry("CVE-2023-1370", "net.minidev.json.parser.JSONParserBase",
                    "readArray", "readObject"),
            entry("CVE-2023-2976", "com.google.common.io.FileBackedOutputStream",
                    "<init>"),
            entry("CVE-2023-3635", "okio.GzipSource",
                    "consumeHeader"),
            entry("CVE-2023-5072", "org.json.JSONTokener",
                    "nextValue"),
            // The advisory names Criteria.parse, but this is what the fix changed.
            entry("CVE-2023-51074", "com.jayway.jsonpath.internal.path.PathCompiler",
                    "readBracketPropertyToken"),
            entry("CVE-2024-25710", "org.apache.commons.compress.archivers.dump.DumpArchiveInputStream",
                    "<init>"),
            entry("CVE-2024-26308", "org.apache.commons.compress.compressors.pack200.Pack200CompressorInputStream",
                    "<init>"),
            entry("CVE-2024-47554", "org.apache.commons.io.input.XmlStreamReader",
                    "<init>"),
            entry("CVE-2025-48734", "org.apache.commons.beanutils.PropertyUtilsBean",
                    "getSimpleProperty"),
            entry("CVE-2025-48924", "org.apache.commons.lang3.ClassUtils",
                    "getClass"),
            entry("CVE-2026-19032", "com.fasterxml.jackson.databind.ext.NioPathDeserializer",
                    "deserialize"),
            entry("CVE-2026-54514", "com.fasterxml.jackson.databind.deser.std.FromStringDeserializer$Std",
                    "_deserialize"),
            entry("CVE-2026-59889", "com.fasterxml.jackson.databind.deser.impl.UnwrappedPropertyHandler",
                    "processUnwrapped"),
            Map.entry("CVE-2026-91777", methods("com.fasterxml.jackson.databind.deser.std."
                    + "MapDeserializer$MapReferringAccumulator", "resolveForwardReference")));

    private static Map.Entry<String, Set<VulnerableMethod>> entry(String cve, String className, String... names) {
        return Map.entry(cve, methods(className, names));
    }

    private static Set<VulnerableMethod> methods(String className, String... names) {
        return Stream.of(names).map(name -> new VulnerableMethod(className, name)).collect(Collectors.toSet());
    }

    static VulnerableMethods missing(String reason) {
        return new VulnerableMethods(null, new TreeSet<>(), reason);
    }

    /** Null if there are none. */
    static VulnerableMethods checkedByHand(List<String> ids) {
        return ids.stream().map(CHECKED_BY_HAND::get).filter(Objects::nonNull).findFirst()
                .map(methods -> new VulnerableMethods(From.HAND, new TreeSet<>(methods), null)).orElse(null);
    }
}
