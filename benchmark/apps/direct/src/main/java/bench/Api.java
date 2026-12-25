package bench;

import org.springframework.web.bind.annotation.*;
import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import org.apache.commons.beanutils.PropertyUtils;
import org.apache.commons.io.FilenameUtils;
import org.apache.commons.io.input.XmlStreamReader;
import org.apache.commons.text.StringSubstitutor;
import org.dom4j.io.SAXReader;
import org.json.JSONObject;

@RestController
public class Api {
    private final Html html;

    Api(Html html) {
        this.html = html;
    }

    @GetMapping("/text")
    String text(@RequestParam String q) {
        return StringSubstitutor.createInterpolator().replace(q);
    }

    @PostMapping("/html")
    String html(@RequestBody String text) {
        return html.clean(text);
    }

    @GetMapping("/file")
    String file(@RequestParam String name) {
        return FilenameUtils.normalize(name);
    }

    @PostMapping("/encoding")
    String encoding(@RequestBody String xml) throws Exception {
        try (var reader = new XmlStreamReader(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)))) {
            return reader.getEncoding();
        }
    }

    @PostMapping("/xml")
    String xml(@RequestBody String xml) throws Exception {
        return new SAXReader().read(new StringReader(xml)).getRootElement().getName();
    }

    @PostMapping("/json")
    int json(@RequestBody String json) {
        return new JSONObject(json).length();
    }

    @GetMapping("/bean")
    String bean(@RequestParam String property) throws Exception {
        return String.valueOf(PropertyUtils.getProperty(new Item(), property));
    }

    public static class Item {
        public String getName() {
            return "item";
        }
    }
}
