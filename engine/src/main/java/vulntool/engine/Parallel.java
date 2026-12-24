package vulntool.engine;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Function;

/** Runs lookups side by side, because each one is mostly waiting for the network. */
final class Parallel {
    private static final int LOOKUPS_AT_ONCE = 10;

    private Parallel() {
    }

    /** The results are in the order of the items. */
    static <T, R> List<R> map(Collection<T> items, Function<T, R> lookup) {
        ExecutorService pool = Executors.newFixedThreadPool(LOOKUPS_AT_ONCE);
        try {
            List<Future<R>> running = new ArrayList<>();
            for (T item : items) {
                running.add(pool.submit(() -> lookup.apply(item)));
            }
            List<R> results = new ArrayList<>();
            for (Future<R> result : running) {
                results.add(result.get());
            }
            return results;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            throw new IllegalStateException(e.getCause());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AnalysisException("Interrupted while looking up packages", e);
        } finally {
            pool.shutdownNow();
        }
    }
}
