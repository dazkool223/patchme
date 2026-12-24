package vulntool.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;

/**
 * A local server that answers OSV's /v1/query with responses recorded from api.osv.dev on 24 Dec 2026.
 * A package without a recording gets a 500, so a wrong request cannot look like a clean result.
 */
public class RecordedOsv implements AutoCloseable {
    private final HttpServer server;

    public RecordedOsv() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/query", this::answer);
        server.start();
    }

    public URI baseUrl() {
        return URI.create("http://localhost:" + server.getAddress().getPort());
    }

    private void answer(HttpExchange exchange) throws IOException {
        try (exchange) {
            JsonNode request = new ObjectMapper().readTree(exchange.getRequestBody());
            String recording = recordingFor(request);
            try (InputStream body = RecordedOsv.class.getResourceAsStream("/osv/" + recording)) {
                if (body == null) {
                    exchange.sendResponseHeaders(500, -1);
                    return;
                }
                byte[] bytes = body.readAllBytes();
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        }
    }

    private static String recordingFor(JsonNode request) {
        String name = request.at("/package/purl").asText()
                .replace("pkg:maven/", "")
                .replaceAll("[/@]", "_");
        String pageToken = request.path("page_token").asText("");
        return name + (pageToken.isEmpty() ? "" : "." + pageToken) + ".json";
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
