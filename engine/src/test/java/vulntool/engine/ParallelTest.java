package vulntool.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class ParallelTest {
    /** As many as one source is sent at once. */
    @Test
    void runsTwentyLookupsSideBySide() {
        CountDownLatch together = new CountDownLatch(20);

        assertThat(Parallel.map(IntStream.range(0, 20).boxed().toList(), item -> {
            together.countDown();
            try {
                return together.await(2, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                return false;
            }
        })).containsOnly(true);
    }
}
