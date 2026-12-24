package vulntool.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/** Looks up advisories for a package version in OSV (https://osv.dev). */
final class OsvClient {
    private final JsonHttp http = new JsonHttp("OSV");
    private final URI queryUrl;

    OsvClient(URI baseUrl) {
        this.queryUrl = baseUrl.resolve("/v1/query");
    }

    List<JsonNode> advisoriesFor(MavenPackage dependency) {
        List<JsonNode> advisories = new ArrayList<>();
        String pageToken = "";
        do {
            ObjectNode query = JsonNodeFactory.instance.objectNode();
            query.putObject("package").put("purl", dependency.purl());
            if (!pageToken.isEmpty()) {
                query.put("page_token", pageToken);
            }
            JsonNode page = http.post(queryUrl, query);
            page.path("vulns").forEach(advisories::add);
            pageToken = page.path("next_page_token").asText("");
        } while (!pageToken.isEmpty());
        return advisories;
    }
}
