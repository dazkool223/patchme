package vulntool.engine;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import vulntool.engine.JsonHttp.LookupException;

/**
 * What EPSS and CISA KEV say about a set of CVEs.
 *
 * @param epss probability of exploitation by CVE, or null if EPSS was not checked
 * @param kevDates date added to KEV by CVE, or null if KEV was not checked
 */
record Threats(Map<String, Double> epss, Map<String, String> kevDates) {
    private static final int EPSS_PAGE_SIZE = 100;

    /** A source that fails is left out completely and added to the gaps: half its scores would skew the order. */
    static Threats lookUp(DataSources sources, List<String> cves, Collection<Gap> gaps) {
        if (cves.isEmpty()) {
            return new Threats(Map.of(), Map.of());
        }
        Map<String, Double> epss = null;
        Map<String, String> kevDates = null;
        try {
            epss = epssScores(sources.epss(), cves);
        } catch (LookupException e) {
            gaps.add(Gap.ofSource("EPSS", e.getMessage()));
        }
        try {
            kevDates = kevDates(sources.kev());
        } catch (LookupException e) {
            gaps.add(Gap.ofSource("CISA KEV", e.getMessage()));
        }
        return new Threats(epss, kevDates);
    }

    private static Map<String, Double> epssScores(URI url, List<String> cves) {
        JsonHttp http = new JsonHttp("EPSS");
        Map<String, Double> scores = new HashMap<>();
        for (int from = 0; from < cves.size(); from += EPSS_PAGE_SIZE) {
            List<String> batch = cves.subList(from, Math.min(from + EPSS_PAGE_SIZE, cves.size()));
            JsonNode response = http.get(URI.create(
                    url + "?limit=" + EPSS_PAGE_SIZE + "&cve=" + String.join(",", batch)));
            for (JsonNode score : listIn(response, "data", "EPSS")) {
                scores.put(score.path("cve").asText(), score.path("epss").asDouble());
            }
        }
        return scores;
    }

    private static Map<String, String> kevDates(URI url) {
        Map<String, String> dates = new HashMap<>();
        for (JsonNode entry : listIn(new JsonHttp("CISA KEV").get(url), "vulnerabilities", "CISA KEV")) {
            dates.put(entry.path("cveID").asText(), entry.path("dateAdded").asText());
        }
        return dates;
    }

    private static JsonNode listIn(JsonNode response, String field, String source) {
        if (!response.path(field).isArray()) {
            throw new LookupException(source + " sent a response without '" + field + "'", false);
        }
        return response.path(field);
    }
}
