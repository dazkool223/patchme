package vulntool.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import vulntool.engine.JsonHttp.LookupException;

/** Not through the main seam, because there it would take as long as the real time limit. */
class JsonHttpTest {
    private static final Duration LONG_ENOUGH = Duration.ofSeconds(20);

    @Test
    void triesAgainWhenItCannotConnect() throws Exception {
        HttpServer server = HttpServer.create();
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, 2);
            exchange.getResponseBody().write("{}".getBytes());
            exchange.close();
        });
        InetSocketAddress address = unusedAddress();
        JsonHttp http = new JsonHttp("OSV", LONG_ENOUGH, wait -> {
            try {
                server.bind(address, 0);
                server.start();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        try {
            assertThat(http.get(uri(address)).isObject()).isTrue();
        } finally {
            server.stop(0);
        }
    }

    @Test
    void triesAgainWhenTheConnectionDropsHalfway() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
            Thread answers = new Thread(() -> {
                try {
                    answer(server, "{");
                    answer(server, "{}");
                } catch (IOException e) {
                    // The test fails on its own assertion.
                }
            });
            answers.setDaemon(true);
            answers.start();
            JsonHttp http = new JsonHttp("OSV", LONG_ENOUGH, wait -> { });

            assertThat(http.get(uri((InetSocketAddress) server.getLocalSocketAddress())).isObject()).isTrue();
        }
    }

    @Test
    void triesOnlyOnceMoreAndThenStopsAskingThatSource() throws Exception {
        AtomicInteger retries = new AtomicInteger();
        URI uri = uri(unusedAddress());
        JsonHttp http = new JsonHttp("OSV", LONG_ENOUGH, wait -> retries.incrementAndGet());

        for (int request = 0; request < 2; request++) {
            assertThatThrownBy(() -> http.get(uri))
                    .isInstanceOf(LookupException.class).hasMessage("Could not reach OSV");
        }

        assertThat(retries).hasValue(1);
    }

    @Test
    void triesAgainAfterTheTimeABusySourceAsksFor() throws Exception {
        try (BusySource source = new BusySource(429, "7", 1)) {
            assertThat(source.http.get(source.uri()).isObject()).isTrue();

            assertThat(source.waits).containsExactly(Duration.ofSeconds(7));
        }
    }

    @Test
    void waitsLongerEachTimeIfABusySourceDoesNotSayHowLong() throws Exception {
        try (BusySource source = new BusySource(503, null, 3)) {
            assertThat(source.http.get(source.uri()).isObject()).isTrue();

            assertThat(source.waits).containsExactly(
                    Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(4));
        }
    }

    @Test
    void waitsItsOwnTimeIfABusySourceGivesADate() throws Exception {
        try (BusySource source = new BusySource(503, "Fri, 25 Dec 2026 10:00:00 GMT", 1)) {
            assertThat(source.http.get(source.uri()).isObject()).isTrue();

            assertThat(source.waits).containsExactly(Duration.ofSeconds(1));
        }
    }

    @Test
    void stopsAskingASourceThatStaysBusy() throws Exception {
        try (BusySource source = new BusySource(429, null, Integer.MAX_VALUE)) {
            for (int request = 0; request < 2; request++) {
                assertThatThrownBy(() -> source.http.get(source.uri()))
                        .isInstanceOf(LookupException.class).hasMessage("OSV answered 429");
            }

            assertThat(source.requests).hasValue(4);
        }
    }

    @Test
    void doesNotWaitForASourceThatAsksForTooLong() throws Exception {
        try (BusySource source = new BusySource(429, "3600", Integer.MAX_VALUE)) {
            assertThatThrownBy(() -> source.http.get(source.uri()))
                    .isInstanceOf(LookupException.class).hasMessage("OSV answered 429");

            assertThat(source.waits).isEmpty();
            assertThat(source.requests).hasValue(1);
        }
    }

    @Test
    void sendsASourceAtMostTwentyRequestsAtOnce() throws Exception {
        AtomicInteger now = new AtomicInteger();
        AtomicInteger most = new AtomicInteger();
        CountDownLatch full = new CountDownLatch(20);
        ExecutorService threads = Executors.newCachedThreadPool();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(threads);
        server.createContext("/", exchange -> {
            most.accumulateAndGet(now.incrementAndGet(), Math::max);
            full.countDown();
            try {
                full.await(10, TimeUnit.SECONDS);
                // Time for a request too many to arrive.
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            now.decrementAndGet();
            exchange.sendResponseHeaders(200, 2);
            exchange.getResponseBody().write("{}".getBytes());
            exchange.close();
        });
        server.start();
        try {
            JsonHttp http = new JsonHttp("OSV", LONG_ENOUGH, wait -> { });
            List<Future<JsonNode>> answers = new ArrayList<>();
            for (int request = 0; request < 30; request++) {
                answers.add(threads.submit(() -> http.get(uri(server.getAddress()))));
            }
            for (Future<JsonNode> answer : answers) {
                assertThat(answer.get().isObject()).isTrue();
            }

            assertThat(most).hasValue(20);
        } finally {
            server.stop(0);
            threads.shutdownNow();
        }
    }

    /** Refuses the first requests, and then answers. */
    private static final class BusySource implements AutoCloseable {
        final AtomicInteger requests = new AtomicInteger();
        final List<Duration> waits = new ArrayList<>();
        final JsonHttp http = new JsonHttp("OSV", LONG_ENOUGH, waits::add);
        private final HttpServer server;

        BusySource(int status, String retryAfter, int refusals) throws IOException {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/", exchange -> {
                try (exchange) {
                    if (requests.incrementAndGet() <= refusals) {
                        if (retryAfter != null) {
                            exchange.getResponseHeaders().add("Retry-After", retryAfter);
                        }
                        exchange.sendResponseHeaders(status, -1);
                    } else {
                        exchange.sendResponseHeaders(200, 2);
                        exchange.getResponseBody().write("{}".getBytes());
                    }
                }
            });
            server.start();
        }

        URI uri() {
            return JsonHttpTest.uri(server.getAddress());
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    /** Promises two bytes, sends the body, and hangs up. */
    private static void answer(ServerSocket server, String body) throws IOException {
        try (Socket socket = server.accept()) {
            socket.getInputStream().read();
            socket.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\n" + body).getBytes());
            socket.shutdownOutput();
            socket.getInputStream().readAllBytes();
        }
    }

    private static InetSocketAddress unusedAddress() throws Exception {
        try (ServerSocket free = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
            return (InetSocketAddress) free.getLocalSocketAddress();
        }
    }

    private static URI uri(InetSocketAddress address) {
        return URI.create("http://127.0.0.1:" + address.getPort() + "/");
    }

    /** The timeout of an HttpRequest stops counting once the headers have arrived. */
    @Test
    @Timeout(value = 10, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void givesUpOnAResponseThatStopsHalfway() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(200, 100);
            exchange.getResponseBody().write('{');
            exchange.getResponseBody().flush();
            try {
                done.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        });
        server.start();
        try {
            URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
            JsonHttp http = new JsonHttp("EPSS", Duration.ofMillis(500), wait -> { });

            assertThatThrownBy(() -> http.get(uri))
                    .isInstanceOf(LookupException.class).hasMessage("EPSS took too long to answer");
        } finally {
            done.countDown();
            server.stop(0);
        }
    }
}
