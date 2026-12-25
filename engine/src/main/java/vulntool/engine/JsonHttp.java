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
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;

/**
 * Fetches JSON and files from one named data source. Every failure is a {@link LookupException}. A connection that fails is tried
 * once more, and a request that a busy source refuses up to three times more. If that does not help, later requests fail
 * straight away instead of each waiting as long.
 *
 * <p>Use one instance per source for a whole scan, because the limit on requests at once is per instance.
 */
final class JsonHttp {
    private static final HttpClient HTTP = HttpClient.newBuilder()
            // GitHub redirects from the old name of a repository.
            .followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10)).build();
    private static final ObjectMapper JSON = new ObjectMapper();
    static final int MOST_AT_ONCE = 20;
    private static final int MOST_RETRIES_WHEN_BUSY = 3;
    private static final Duration LONGEST_WAIT = Duration.ofSeconds(30);

    private final String source;
    private final Duration timeLimit;
    private final Consumer<Duration> pause;
    private final Semaphore free = new Semaphore(MOST_AT_ONCE);
    /** Why this source is not asked any more, or null if it still is. */
    private volatile LookupException givenUp;

    JsonHttp(String source) {
        this(source, Duration.ofSeconds(30), JsonHttp::sleep);
    }

    /**
     * @param timeLimit for a whole response
     * @param pause waits before a request is tried again
     */
    JsonHttp(String source, Duration timeLimit, Consumer<Duration> pause) {
        this.source = source;
        this.timeLimit = timeLimit;
        this.pause = pause;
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

    /** Any file. Returns null if the source answers 404. */
    byte[] download(URI uri) {
        try {
            return bodyOf(HttpRequest.newBuilder(uri).GET());
        } catch (LookupException e) {
            if (e.status == 404) {
                return null;
            }
            throw e;
        }
    }

    private JsonNode send(HttpRequest.Builder request) {
        try {
            return JSON.readTree(bodyOf(request));
        } catch (IOException e) {
            throw new LookupException(source + " sent a response that is not JSON");
        }
    }

    private byte[] bodyOf(HttpRequest.Builder request) {
        HttpResponse<byte[]> response = askPolitely(request.build());
        if (response.statusCode() != 200) {
            throw new LookupException(source + " answered " + response.statusCode(), response.statusCode());
        }
        return response.body();
    }

    /** Keeps its place while it waits, so that a busy source gets fewer requests. */
    private HttpResponse<byte[]> askPolitely(HttpRequest request) {
        try {
            free.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AnalysisException("Interrupted while waiting for " + source, e);
        }
        try {
            HttpResponse<byte[]> response = connect(request);
            for (int retry = 0; isBusy(response); retry++) {
                Duration wait = waitAskedFor(response).orElse(Duration.ofSeconds(1L << retry));
                if (retry == MOST_RETRIES_WHEN_BUSY || wait.compareTo(LONGEST_WAIT) > 0) {
                    givenUp = new LookupException(source + " answered " + response.statusCode(), response.statusCode());
                    throw givenUp;
                }
                pause.accept(wait);
                response = connect(request);
            }
            return response;
        } finally {
            free.release();
        }
    }

    private static boolean isBusy(HttpResponse<?> response) {
        return response.statusCode() == 429 || response.statusCode() == 503;
    }

    /** Empty if the source does not say, or gives a date instead of a number of seconds. */
    private static Optional<Duration> waitAskedFor(HttpResponse<?> response) {
        return response.headers().firstValue("Retry-After").filter(value -> value.matches("\\d{1,9}"))
                .map(value -> Duration.ofSeconds(Long.parseLong(value)));
    }

    private HttpResponse<byte[]> connect(HttpRequest request) {
        try {
            return exchange(request);
        } catch (IOException e) {
            return connectAgain(request);
        }
    }

    private HttpResponse<byte[]> connectAgain(HttpRequest request) {
        pause.accept(Duration.ofSeconds(1));
        try {
            return exchange(request);
        } catch (ConnectException | HttpConnectTimeoutException e) {
            givenUp = new LookupException("Could not reach " + source);
            throw givenUp;
        } catch (IOException e) {
            throw new LookupException("The request to " + source + " failed");
        }
    }

    /** @throws IOException if the connection failed */
    private HttpResponse<byte[]> exchange(HttpRequest request) throws IOException {
        if (givenUp != null) {
            throw givenUp;
        }
        // Not HttpRequest.timeout, which stops counting once the headers have arrived.
        CompletableFuture<HttpResponse<byte[]>> sent = HTTP.sendAsync(request, BodyHandlers.ofByteArray());
        try {
            return sent.get(timeLimit.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            sent.cancel(true);
            throw new LookupException(source + " took too long to answer");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException cause) {
                throw cause;
            }
            throw new LookupException("The request to " + source + " failed");
        } catch (InterruptedException e) {
            sent.cancel(true);
            Thread.currentThread().interrupt();
            throw new AnalysisException("Interrupted while waiting for " + source, e);
        }
    }

    private static void sleep(Duration time) {
        try {
            Thread.sleep(time.toMillis());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AnalysisException("Interrupted while waiting to try again", e);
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
