package vulntool.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;

/** Fetches JSON from one named data source. Every failure is a {@link LookupException}. */
final class JsonHttp {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String source;

    JsonHttp(String source) {
        this.source = source;
    }

    JsonNode get(URI uri) {
        return send(HttpRequest.newBuilder(uri).GET());
    }

    JsonNode post(URI uri, JsonNode body) {
        return send(HttpRequest.newBuilder(uri)
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString(body.toString())));
    }

    private JsonNode send(HttpRequest.Builder request) {
        HttpResponse<byte[]> response;
        try {
            response = HTTP.send(request.timeout(Duration.ofSeconds(30)).build(), BodyHandlers.ofByteArray());
        } catch (ConnectException | HttpConnectTimeoutException e) {
            throw new LookupException("Could not reach " + source, true);
        } catch (IOException e) {
            throw new LookupException("The request to " + source + " failed", false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AnalysisException("Interrupted while waiting for " + source, e);
        }
        if (response.statusCode() != 200) {
            throw new LookupException(source + " answered " + response.statusCode(), false);
        }
        try {
            return JSON.readTree(response.body());
        } catch (IOException e) {
            throw new LookupException(source + " sent a response that is not JSON", false);
        }
    }

    /** A lookup failed. The message is the reason shown in the report. */
    static final class LookupException extends RuntimeException {
        private final boolean unreachable;

        LookupException(String message, boolean unreachable) {
            super(message);
            this.unreachable = unreachable;
        }

        /** No connection could be made, so asking the same source again is pointless. */
        boolean unreachable() {
            return unreachable;
        }
    }
}
