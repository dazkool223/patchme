package bench;

import com.google.common.base.*;
import com.google.common.base.Objects;
import com.google.common.collect.*;
import com.google.common.hash.Hashing;
import com.google.common.io.*;
import com.google.common.util.concurrent.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Executors;
import org.springframework.web.bind.annotation.*;

@RestController
public class Names {
    private final ListeningExecutorService pool =
            MoreExecutors.listeningDecorator(Executors.newFixedThreadPool(2));

    @GetMapping("/names/join")
    String join(@RequestParam List<String> names) {
        return Joiner.on(", ").skipNulls().join(names);
    }

    @GetMapping("/names/split")
    List<String> split(@RequestParam String names) {
        return Splitter.on(',').trimResults().omitEmptyStrings().splitToList(names);
    }

    @GetMapping("/names/or-default")
    String orDefault(@RequestParam(required = false) String name) {
        return Objects.firstNonNull(name, "nobody");
    }

    @GetMapping("/names/describe")
    String describe(@RequestParam String name) {
        return Objects.toStringHelper(this).add("name", name).toString();
    }

    @GetMapping("/names/describe-newer")
    String describeNewer(@RequestParam String name) {
        return MoreObjects.toStringHelper(this).add("name", name).toString();
    }

    @GetMapping("/names/ascii")
    String ascii(@RequestParam String name) {
        return CharMatcher.ASCII.retainFrom(name);
    }

    @GetMapping("/names/digits")
    String digits(@RequestParam String name) {
        return CharMatcher.inRange('0', '9').retainFrom(name);
    }

    @GetMapping("/names/length")
    String length(@RequestParam String name) throws Exception {
        ListenableFuture<String> found = pool.submit(() -> name);
        return Futures.transform(found, (String text) -> "" + text.length()).get();
    }

    @GetMapping("/names/log")
    void log(@RequestParam String name) {
        Futures.addCallback(pool.submit(() -> name), new Printer());
    }

    @GetMapping("/names/same-thread")
    void sameThread() {
        MoreExecutors.directExecutor().execute(() -> { });
    }

    @GetMapping("/names/none")
    Iterator<String> none() {
        return Iterators.emptyIterator();
    }

    @GetMapping("/names/unique")
    Set<String> unique(@RequestParam List<String> names) {
        return ImmutableSet.copyOf(names);
    }

    @GetMapping("/names/count")
    int count(@RequestParam List<String> names) {
        Multiset<String> counted = HashMultiset.create(names);
        return counted.entrySet().size();
    }

    @GetMapping("/names/time")
    String time() {
        Stopwatch watch = Stopwatch.createStarted();
        return watch.stop().toString();
    }

    @GetMapping("/names/hash")
    String hash(@RequestParam String name) {
        return Hashing.sha256().hashString(name, StandardCharsets.UTF_8).toString();
    }

    @PostMapping("/names/read")
    String read(InputStream body) throws IOException {
        return CharStreams.toString(new InputStreamReader(body, Charsets.UTF_8));
    }

    @GetMapping("/names/close")
    void close() throws IOException {
        Closeables.close(new StringReader(""), true);
    }

    @GetMapping("/names/file")
    String file(@RequestParam String file) {
        return Files.getFileExtension(file);
    }

    static class Printer implements FutureCallback<String> {
        @Override
        public void onSuccess(String result) {
            System.out.println(result);
        }

        @Override
        public void onFailure(Throwable failure) {
            throw new IllegalStateException(failure);
        }
    }

    static class NotBlank implements Predicate<String> {
        @Override
        public boolean apply(String text) {
            return !Strings.isNullOrEmpty(text);
        }
    }
}
