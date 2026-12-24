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

/**
 * Fetches JSON from one named data source. Every failure is a {@link LookupException}. Once no connection can be made,
 * later requests fail straight away instead of each waiting for a timeout.
 */
final class JsonHttp {
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String source;
    private volatile LookupException unreachable;

    JsonHttp(String source) {
        this.source = source;
    }

    JsonNode get(URI uri) {
        return send(HttpRequest.newBuilder(uri).GET());
    }

    /** Returns null if the source answers 404. */
    JsonNode find(URI uri) {
        try {
            return get(uri);
        } catch (LookupException e) {
            if (e.status == 404) {
                return null;
            }
            throw e;
        }
    }

    JsonNode post(URI uri, JsonNode body) {
        return send(HttpRequest.newBuilder(uri)
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString(body.toString())));
    }

    private JsonNode send(HttpRequest.Builder request) {
        if (unreachable != null) {
            throw unreachable;
        }
        HttpResponse<byte[]> response;
        try {
            response = HTTP.send(request.timeout(Duration.ofSeconds(30)).build(), BodyHandlers.ofByteArray());
        } catch (ConnectException | HttpConnectTimeoutException e) {
            unreachable = new LookupException("Could not reach " + source);
            throw unreachable;
        } catch (IOException e) {
            throw new LookupException("The request to " + source + " failed");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AnalysisException("Interrupted while waiting for " + source, e);
        }
        if (response.statusCode() != 200) {
            throw new LookupException(source + " answered " + response.statusCode(), response.statusCode());
        }
        try {
            return JSON.readTree(response.body());
        } catch (IOException e) {
            throw new LookupException(source + " sent a response that is not JSON");
        }
    }

    /** A lookup failed. The message is the reason shown in the report. */
    static final class LookupException extends RuntimeException {
        private final int status;

        LookupException(String message) {
            this(message, 0);
        }

        private LookupException(String message, int status) {
            super(message);
            this.status = status;
        }
    }
}
