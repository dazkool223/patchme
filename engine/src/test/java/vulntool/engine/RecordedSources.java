package vulntool.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A local server that answers for OSV, EPSS and KEV with responses recorded on 24 Dec 2026. The KEV recording is cut
 * down to Java libraries. A package without a recording gets a 500, so a wrong request cannot look like a clean result.
 */
public class RecordedSources implements AutoCloseable {
    private final ObjectMapper json = new ObjectMapper();
    private final Set<String> broken = ConcurrentHashMap.newKeySet();
    private final HttpServer server;

    public RecordedSources() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/query", exchange -> send(exchange, osvRecording(exchange)));
        server.createContext("/epss", exchange -> send(exchange, epssFor(exchange)));
        server.createContext("/kev", exchange -> send(exchange, recording("/kev.json")));
        server.start();
    }

    public DataSources sources() {
        String base = "http://localhost:" + server.getAddress().getPort();
        return new DataSources(URI.create(base), URI.create(base + "/epss"), URI.create(base + "/kev"));
    }

    /** Makes a path answer 500 from now on. */
    void breakPath(String path) {
        broken.add(path);
    }

    private void send(HttpExchange exchange, byte[] body) throws IOException {
        try (exchange) {
            if (body == null || broken.contains(exchange.getHttpContext().getPath())) {
                exchange.sendResponseHeaders(500, -1);
                return;
            }
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
        }
    }

    private byte[] osvRecording(HttpExchange exchange) throws IOException {
        JsonNode request = json.readTree(exchange.getRequestBody());
        String name = request.at("/package/purl").asText()
                .replace("pkg:maven/", "")
                .replaceAll("[/@]", "_");
        String pageToken = request.path("page_token").asText("");
        return recording("/osv/" + name + (pageToken.isEmpty() ? "" : "." + pageToken) + ".json");
    }

    /** Like the real API: only the CVEs asked for, and only the first 100 of them. */
    private byte[] epssFor(HttpExchange exchange) throws IOException {
        List<String> asked = List.of(exchange.getRequestURI().getQuery().replaceFirst(".*cve=([^&]*).*", "$1").split(","));
        ObjectNode response = (ObjectNode) json.readTree(recording("/epss.json"));
        ArrayNode matching = json.createArrayNode();
        for (JsonNode score : response.path("data")) {
            if (asked.subList(0, Math.min(100, asked.size())).contains(score.path("cve").asText())) {
                matching.add(score);
            }
        }
        response.set("data", matching);
        return json.writeValueAsBytes(response);
    }

    private static byte[] recording(String name) throws IOException {
        try (InputStream body = RecordedSources.class.getResourceAsStream(name)) {
            return body == null ? null : body.readAllBytes();
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
