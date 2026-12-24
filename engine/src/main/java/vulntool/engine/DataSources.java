package vulntool.engine;

import java.net.URI;

/** Where the public vulnerability data comes from. */
public record DataSources(URI osv, URI epss, URI kev, URI depsDev) {
    public static final DataSources PUBLIC = new DataSources(
            URI.create("https://api.osv.dev"),
            URI.create("https://api.first.org/data/v1/epss"),
            URI.create("https://www.cisa.gov/sites/default/files/feeds/known_exploited_vulnerabilities.json"),
            URI.create("https://api.deps.dev/v3/query"));
}
