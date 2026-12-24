package vulntool.engine;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Where a Finding comes in the order, and why: KEV first, then EPSS, then severity.
 *
 * @param knownExploited null if KEV was not checked or there is no CVE id to look up
 * @param epss null if EPSS was not checked, has no score, or there is no CVE id to look up
 * @param severity null if the advisory gives none
 */
record Priority(int rank, Boolean knownExploited, Double epss, String severity, String reason) {
    private static final List<String> SEVERITIES = List.of("LOW", "MODERATE", "HIGH", "CRITICAL");

    /** Ranks the most urgent first. A missing value counts as the lowest. */
    static final Comparator<Priority> MOST_URGENT_FIRST = Comparator
            .comparing((Priority p) -> Boolean.TRUE.equals(p.knownExploited))
            .thenComparing(p -> p.epss == null ? -1.0 : p.epss)
            .thenComparing(p -> SEVERITIES.indexOf(p.severity == null ? "" : p.severity))
            .reversed();

    static Priority of(List<String> cves, String severity, Threats threats) {
        String severityReason = "severity " + (severity == null ? "unknown" : severity);
        if (cves.isEmpty()) {
            return new Priority(0, null, null, severity,
                    "No CVE id to look up in CISA KEV or EPSS; " + severityReason);
        }

        Boolean knownExploited = null;
        String kevReason = "CISA KEV not checked";
        if (threats.kevDates() != null) {
            String added = cves.stream().map(threats.kevDates()::get).filter(Objects::nonNull).findFirst().orElse(null);
            knownExploited = added != null;
            kevReason = added == null
                    ? "Not in CISA KEV"
                    : "Known to be exploited (in CISA KEV since " + added + ")";
        }

        Double epss = null;
        String epssReason = "EPSS not checked";
        if (threats.epss() != null) {
            epss = cves.stream().map(threats.epss()::get).filter(Objects::nonNull)
                    .max(Comparator.naturalOrder()).orElse(null);
            epssReason = epss == null ? "no EPSS score" : "EPSS " + percent(epss);
        }
        return new Priority(0, knownExploited, epss, severity,
                kevReason + "; " + epssReason + "; " + severityReason);
    }

    Priority withRank(int newRank) {
        return new Priority(newRank, knownExploited, epss, severity, reason);
    }

    private static String percent(double probability) {
        return probability < 0.001 ? "under 0.1%" : String.format(Locale.ROOT, "%.1f%%", probability * 100);
    }
}
