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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A local server that answers for OSV, EPSS and KEV with responses recorded on 24 Dec 2026. The KEV recording is cut
 * down to Java libraries. A package without a recording gets a 500, so a wrong request cannot look like a clean result.
 */
public class RecordedSources implements AutoCloseable {
    private final ObjectMapper json = new ObjectMapper();
    private final Set<String> broken = ConcurrentHashMap.newKeySet();
    private final Set<String> publishedVersions = ConcurrentHashMap.newKeySet();
    private final Map<String, List<String>> packagesBySha1 = new ConcurrentHashMap<>();
    private final Map<String, byte[]> files = new ConcurrentHashMap<>();
    private final java.util.Queue<String> asked = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final java.util.Queue<String> askedFor = new java.util.concurrent.ConcurrentLinkedQueue<>();
    private final HttpServer server;

    public RecordedSources() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/v1/query", exchange -> send(exchange, osvRecording(exchange)));
        server.createContext("/epss", exchange -> send(exchange, epssFor(exchange)));
        server.createContext("/kev", exchange -> send(exchange, recording("/kev.json")));
        server.createContext("/deps", exchange -> send(exchange, packagesByHash(exchange)));
        server.createContext("/github", exchange -> send(exchange, files.get(exchange.getRequestURI().getPath())));
        server.createContext("/maven", exchange -> send(exchange, files.get(exchange.getRequestURI().getPath())));
        server.start();
    }

    /** Makes GitHub or Maven Central have a file. Paths start with /github or /maven. */
    void publishFile(String path, byte[] content) {
        files.put(path, content);
    }

    public DataSources sources() {
        String base = "http://localhost:" + server.getAddress().getPort();
        return new DataSources(URI.create(base), URI.create(base + "/epss"), URI.create(base + "/kev"),
                URI.create(base + "/deps"), URI.create(base + "/github"), URI.create(base + "/maven"));
    }

    /** Makes a path answer 500 from now on. */
    public void breakPath(String path) {
        broken.add(path);
    }

    /** Makes deps.dev know a JAR. Packages are group:artifact:version. */
    void publish(byte[] jar, String... packages) {
        try {
            packagesBySha1.put(
                    Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest(jar)), List.of(packages));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** OSV knows every package, but the others answer 404 for what they do not have. */
    private static boolean canBeMissing(HttpExchange exchange) {
        return Set.of("/deps", "/github", "/maven").contains(exchange.getHttpContext().getPath());
    }

    /** Makes deps.dev know versions, as group:artifact:version. */
    void publishVersions(String... versions) {
        publishedVersions.addAll(List.of(versions));
    }

    private byte[] packagesByHash(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if (path.startsWith("/deps/systems/maven/packages/")) {
            String name = path.replace("/deps/systems/maven/packages/", "") + ":";
            ObjectNode found = json.createObjectNode();
            publishedVersions.stream().filter(v -> v.startsWith(name)).forEach(v -> found.withArray("versions")
                    .addObject().putObject("versionKey").put("version", v.substring(name.length())));
            return found.isEmpty() ? null : json.writeValueAsBytes(found);
        }
        String hash = exchange.getRequestURI().getQuery().replaceFirst(".*hash\\.value=", "");
        if (!packagesBySha1.containsKey(hash)) {
            return null;
        }
        ObjectNode response = json.createObjectNode();
        for (String name : packagesBySha1.get(hash)) {
            int version = name.lastIndexOf(':');
            response.withArray("results").addObject().putObject("version").putObject("versionKey")
                    .put("system", "MAVEN")
                    .put("name", name.substring(0, version))
                    .put("version", name.substring(version + 1));
        }
        return json.writeValueAsBytes(response);
    }

    /** How often a path has been asked, such as /github. */
    long requests(String path) {
        return asked.stream().filter(path::equals).count();
    }

    /** How often one file has been asked for. */
    long requestsFor(String file) {
        return askedFor.stream().filter(file::equals).count();
    }

    private void send(HttpExchange exchange, byte[] body) throws IOException {
        asked.add(exchange.getHttpContext().getPath());
        askedFor.add(exchange.getRequestURI().getPath());
        try (exchange) {
            boolean isBroken = broken.contains(exchange.getHttpContext().getPath());
            if (body == null || isBroken) {
                exchange.sendResponseHeaders(body == null && !isBroken && canBeMissing(exchange) ? 404 : 500, -1);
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
