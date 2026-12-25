package bench;

import org.springframework.web.bind.annotation.*;
import com.jayway.jsonpath.JsonPath;
import java.io.ByteArrayInputStream;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import org.apache.commons.compress.compressors.CompressorStreamFactory;
import org.apache.commons.text.WordUtils;
import org.yaml.snakeyaml.Yaml;

@RestController
public class Api {
    private final OkHttpClient http = new OkHttpClient();

    @PostMapping("/name")
    Object name(@RequestBody String json) {
        return JsonPath.read(json, "$['name']");
    }

    @GetMapping("/fetch")
    String fetch(@RequestParam String url) throws Exception {
        try (var response = http.newCall(new Request.Builder().url(url).build()).execute()) {
            return response.body().string();
        }
    }

    @PostMapping("/unpack")
    int unpack(@RequestParam String type, @RequestBody byte[] data) throws Exception {
        try (var in = new CompressorStreamFactory().createCompressorInputStream(type, new ByteArrayInputStream(data))) {
            return in.readAllBytes().length;
        }
    }

    @PostMapping("/yaml")
    String yaml(@RequestBody String yaml) {
        return String.valueOf((Object) new Yaml().load(yaml));
    }

    @GetMapping("/words")
    String words(@RequestParam String q) {
        return WordUtils.capitalize(q);
    }
}
