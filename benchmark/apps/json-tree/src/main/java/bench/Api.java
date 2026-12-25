package bench;

import org.springframework.web.bind.annotation.*;
import com.fasterxml.jackson.databind.ObjectMapper;

@RestController
public class Api {
    @PostMapping("/size")
    int size(@RequestBody String json) throws Exception {
        return new ObjectMapper().readTree(json).size();
    }
}
