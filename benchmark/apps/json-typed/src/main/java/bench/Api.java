package bench;

import org.springframework.web.bind.annotation.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.InetSocketAddress;
import java.nio.file.Path;

@RestController
public class Api {
    @PostMapping("/server")
    String server(@RequestBody String json) throws Exception {
        Server server = new ObjectMapper().readValue(json, Server.class);
        return server.address + " " + server.log;
    }

    public static class Server {
        public InetSocketAddress address;
        public Path log;
    }
}
