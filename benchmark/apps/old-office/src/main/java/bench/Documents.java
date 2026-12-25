package bench;

import java.io.*;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.web.bind.annotation.*;
import org.yaml.snakeyaml.*;
import org.yaml.snakeyaml.constructor.*;
import org.yaml.snakeyaml.nodes.*;
import org.yaml.snakeyaml.representer.Representer;

@RestController
public class Documents {
    @PostMapping("/documents/text")
    String text(InputStream body) throws IOException {
        try (PDDocument document = PDDocument.load(body)) {
            return new PDFTextStripper().getText(document);
        }
    }

    @PostMapping("/documents/pages")
    int pages(InputStream body) throws IOException {
        try (PDDocument document = PDDocument.load(body)) {
            return document.getNumberOfPages();
        }
    }

    @PostMapping("/documents/yaml")
    Object yaml(@RequestBody String text) {
        return new Yaml().load(text);
    }

    @PostMapping("/documents/safe-yaml")
    Object safeYaml(@RequestBody String text) {
        return new Yaml(new SafeConstructor()).load(text);
    }

    @PostMapping("/documents/settings")
    Settings settings(@RequestBody String text) {
        return new Yaml(new Constructor(Settings.class)).load(text);
    }

    @PostMapping("/documents/all")
    int all(@RequestBody String text) {
        int count = 0;
        for (Object ignored : new Yaml().loadAll(text)) {
            count++;
        }
        return count;
    }

    @PostMapping("/documents/write")
    String write(@RequestBody Map<String, Object> values) {
        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        return new Yaml(options).dump(values);
    }

    @PostMapping("/documents/write-short")
    String writeShort(@RequestBody Map<String, Object> values) {
        Representer representer = new Representer();
        representer.addClassTag(Settings.class, Tag.MAP);
        return new Yaml(representer).dump(values);
    }

    public static class Settings {
        public String name;
    }

    static class Strict extends SafeConstructor {
        Strict() {
            setAllowDuplicateKeys(false);
        }

        @Override
        protected Object constructObject(Node node) {
            return super.constructObject(node);
        }
    }
}
