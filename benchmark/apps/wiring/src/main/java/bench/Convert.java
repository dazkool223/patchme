package bench;

import org.springframework.web.bind.annotation.*;
import org.json.XML;

@RestController
public class Convert implements ConvertApi {
    @Override
    public String convert(String xml) {
        return XML.toJSONObject(xml).toString();
    }
}
