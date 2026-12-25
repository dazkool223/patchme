package bench;

import org.springframework.web.bind.annotation.*;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.apache.commons.compress.archivers.dump.DumpArchiveInputStream;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.ClassUtils;
import org.apache.commons.text.WordUtils;
import org.dom4j.DocumentHelper;

@RestController
public class Api {
    private final Storage storage;
    private final ExecutorService jobs = Executors.newSingleThreadExecutor();

    Api(Storage storage) {
        this.storage = storage;
    }

    @GetMapping("/open/storage")
    String storage() {
        return storage.create();
    }

    @GetMapping("/types")
    List<String> types(@RequestParam List<String> names) {
        return names.stream().map(name -> {
            try {
                return ClassUtils.getClass(name).getSimpleName();
            } catch (ClassNotFoundException e) {
                return "none";
            }
        }).toList();
    }

    @PostMapping("/open/dump")
    String dump(@RequestBody byte[] data) {
        jobs.submit(new Import(data));
        return "started";
    }

    @GetMapping("/open/words")
    String words(@RequestParam String q) throws Exception {
        return WordUtils.capitalize(IOUtils.toString(new java.io.StringReader(q)))
                + DocumentHelper.createElement("item").getName();
    }

    static class Import implements Runnable {
        private final byte[] data;

        Import(byte[] data) {
            this.data = data;
        }

        @Override
        public void run() {
            try (var archive = new DumpArchiveInputStream(new ByteArrayInputStream(data))) {
                archive.getNextEntry();
            } catch (Exception e) {
                // The data is not an archive.
            }
        }
    }
}
