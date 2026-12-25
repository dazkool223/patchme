package bench;

import com.google.common.io.FileBackedOutputStream;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.function.RouterFunction;
import org.springframework.web.servlet.function.RouterFunctions;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

@Configuration
public class Routes {
    @Bean
    RouterFunction<ServerResponse> buffered() {
        return RouterFunctions.route().POST("/open/buffer", this::buffer).build();
    }

    @SuppressWarnings("UnstableApiUsage")
    ServerResponse buffer(ServerRequest request) throws Exception {
        try (var out = new FileBackedOutputStream(1)) {
            out.write(request.body(byte[].class));
            return ServerResponse.ok().body(out.asByteSource().size());
        }
    }
}
