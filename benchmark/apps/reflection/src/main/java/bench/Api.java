package bench;

import org.springframework.web.bind.annotation.*;
import org.apache.commons.io.IOUtils;

@RestController
public class Api {
    @GetMapping("/run")
    String run(@RequestParam String q) throws Exception {
        Object text = Class.forName("org.apache.commons.text.StringSubstitutor").getMethod("createInterpolator").invoke(null);
        return (String) text.getClass().getMethod("replace", String.class).invoke(text, q);
    }

    @GetMapping("/copy")
    String copy(@RequestParam String q) throws Exception {
        return IOUtils.toString(new java.io.StringReader(q));
    }
}
