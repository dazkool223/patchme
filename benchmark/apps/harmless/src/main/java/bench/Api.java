package bench;

import org.springframework.web.bind.annotation.*;
import com.google.common.collect.ImmutableList;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.apache.commons.beanutils.ConvertUtils;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.text.WordUtils;
import org.dom4j.DocumentHelper;
import org.json.JSONObject;
import org.jsoup.Jsoup;

@RestController
public class Api {
    @GetMapping("/text")
    String text(@RequestParam String q) {
        return WordUtils.capitalize(StringUtils.trimToEmpty(q));
    }

    @PostMapping("/html")
    String html(@RequestBody String text) {
        return Jsoup.parse(text).text();
    }

    @PostMapping("/copy")
    String copy(@RequestBody String text) throws Exception {
        return IOUtils.toString(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), StandardCharsets.UTF_8);
    }

    @GetMapping("/xml")
    String xml(@RequestParam String name) {
        return DocumentHelper.createElement("item").addAttribute("name", name).attributeValue("name");
    }

    @GetMapping("/json")
    String json(@RequestParam String name) {
        return new JSONObject().put("name", name).toString();
    }

    @GetMapping("/number")
    Object number(@RequestParam String q) {
        return ConvertUtils.convert(q, Integer.class);
    }

    @GetMapping("/list")
    Object list(@RequestParam String q) {
        return ImmutableList.of(q, q);
    }

    @PostMapping("/unzip")
    int unzip(@RequestBody byte[] data) throws Exception {
        try (var in = new GzipCompressorInputStream(new ByteArrayInputStream(data))) {
            return in.readAllBytes().length;
        }
    }
}
