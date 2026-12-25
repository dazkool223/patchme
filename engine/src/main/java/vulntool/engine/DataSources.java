package vulntool.engine;

import java.net.URI;

/**
 * Where the public data comes from.
 *
 * @param github for the commits that fixed a vulnerability
 * @param mavenCentral for the versions of a library before and after a fix
 */
public record DataSources(URI osv, URI epss, URI kev, URI depsDev, URI github, URI mavenCentral) {
    public static final DataSources PUBLIC = new DataSources(
            URI.create("https://api.osv.dev"),
            URI.create("https://api.first.org/data/v1/epss"),
            URI.create("https://www.cisa.gov/sites/default/files/feeds/known_exploited_vulnerabilities.json"),
            URI.create("https://api.deps.dev/v3"),
            URI.create("https://github.com"),
            URI.create("https://repo1.maven.org/maven2"));
}
