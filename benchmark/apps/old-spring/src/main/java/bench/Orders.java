package bench;

import java.net.URI;
import java.util.*;
import org.springframework.http.*;
import org.springframework.http.client.*;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.util.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.commons.CommonsMultipartResolver;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.*;

@RestController
public class Orders {
    private final RestTemplate rest = new RestTemplate();

    @GetMapping("/orders/{id}")
    ResponseEntity<String> order(@PathVariable String id) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(id);
    }

    @GetMapping("/orders/remote")
    String remote() {
        ResponseEntity<String> found = rest.getForEntity("http://localhost/", String.class);
        return found.getStatusCode().is2xxSuccessful() ? found.getBody() : "";
    }

    @GetMapping("/orders/reason")
    String reason() {
        return rest.getForEntity("http://localhost/", String.class).getStatusCode().getReasonPhrase();
    }

    @GetMapping("/orders/code")
    int code() {
        return rest.getForEntity("http://localhost/", String.class).getStatusCodeValue();
    }

    @GetMapping("/orders/method")
    String method(@RequestParam String name) {
        HttpMethod method = HttpMethod.resolve(name);
        return method == null ? "" : method.name();
    }

    @GetMapping("/orders/method-switch")
    boolean writes(@RequestParam String name) {
        return EnumSet.of(HttpMethod.POST, HttpMethod.PUT).contains(HttpMethod.valueOf(name));
    }

    @GetMapping("/orders/send")
    String send() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON_UTF8);
        return rest.exchange("http://localhost/", HttpMethod.POST, new HttpEntity<>("{}", headers), String.class).getBody();
    }

    @GetMapping("/orders/uri")
    URI uri() {
        return UriComponentsBuilder.fromHttpUrl("http://localhost/").queryParam("a", "b").build().toUri();
    }

    @GetMapping("/orders/encode")
    String encode(@RequestParam String text) {
        return UriUtils.encode(text, "UTF-8") + HtmlUtils.htmlEscape(text);
    }

    @GetMapping("/orders/timeouts")
    void timeouts() {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1000);
        rest.setRequestFactory(factory);
    }

    @GetMapping("/orders/empty")
    boolean empty(@RequestParam String text) {
        return StringUtils.isEmpty(text);
    }

    @GetMapping("/orders/text")
    boolean text(@RequestParam String text) {
        return StringUtils.hasText(text) && !CollectionUtils.isEmpty(List.of(text));
    }

    @GetMapping("/orders/matches")
    boolean matches(@RequestParam String path) {
        return new AntPathMatcher().match("/orders/**", path);
    }

    @GetMapping("/orders/converter")
    void converter() {
        rest.getMessageConverters().add(new MappingJackson2HttpMessageConverter());
    }

    @GetMapping("/orders/upload")
    void upload() {
        new CommonsMultipartResolver().setMaxUploadSize(1000);
    }

    @GetMapping("/orders/missing")
    void missing() {
        throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No such order");
    }

    static class Log implements ClientHttpRequestInterceptor {
        @Override
        public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
                throws java.io.IOException {
            System.out.println(request.getMethodValue() + " " + request.getURI());
            return execution.execute(request, body);
        }
    }
}
