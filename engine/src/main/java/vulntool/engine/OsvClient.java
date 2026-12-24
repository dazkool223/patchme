package vulntool.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Looks up advisories for a package version in OSV (https://osv.dev). */
final class OsvClient {
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper json = new ObjectMapper();
    private final URI queryUrl;

    OsvClient(URI baseUrl) {
        this.queryUrl = baseUrl.resolve("/v1/query");
    }

    List<JsonNode> advisoriesFor(MavenPackage dependency) {
        List<JsonNode> advisories = new ArrayList<>();
        String pageToken = "";
        do {
            JsonNode page = query(dependency, pageToken);
            page.path("vulns").forEach(advisories::add);
            pageToken = page.path("next_page_token").asText("");
        } while (!pageToken.isEmpty());
        return advisories;
    }

    private JsonNode query(MavenPackage dependency, String pageToken) {
        ObjectNode body = json.createObjectNode();
        body.putObject("package").put("purl", dependency.purl());
        if (!pageToken.isEmpty()) {
            body.put("page_token", pageToken);
        }
        HttpRequest request = HttpRequest.newBuilder(queryUrl)
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString(body.toString()))
                .build();
        try {
            HttpResponse<byte[]> response = http.send(request, BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new AnalysisException("OSV answered " + response.statusCode() + " for "
                        + dependency.name() + " " + dependency.version());
            }
            return json.readTree(response.body());
        } catch (IOException e) {
            throw new AnalysisException("Could not reach OSV at " + queryUrl, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AnalysisException("Interrupted while waiting for OSV", e);
        }
    }
}
