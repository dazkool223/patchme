package vulntool.engine;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import vulntool.engine.JsonHttp.LookupException;

/** Not through the main seam, because there it would take as long as the real time limit. */
class JsonHttpTest {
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
            JsonHttp http = new JsonHttp("EPSS", Duration.ofMillis(500));

            assertThatThrownBy(() -> http.get(uri))
                    .isInstanceOf(LookupException.class).hasMessage("EPSS took too long to answer");
        } finally {
            done.countDown();
            server.stop(0);
        }
    }
}
