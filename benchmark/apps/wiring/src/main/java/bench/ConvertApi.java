package bench;

import org.springframework.web.bind.annotation.*;

@RequestMapping("/admin")
public interface ConvertApi {
    @PostMapping("/convert")
    String convert(@RequestBody String xml);
}
