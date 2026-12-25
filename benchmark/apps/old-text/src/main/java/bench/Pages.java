package bench;

import java.io.*;
import java.util.List;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import org.apache.commons.compress.archivers.tar.*;
import org.apache.commons.compress.archivers.zip.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.*;
import org.jsoup.safety.*;
import org.jsoup.select.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.annotation.RequestBody;

@RestController
public class Pages {
    private static final MediaType JSON = MediaType.parse("application/json");
    private final OkHttpClient client = new OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS)
            .addInterceptor(new Agent()).build();

    @PostMapping("/pages/clean")
    String clean(@RequestBody String html) {
        return Jsoup.clean(html, Whitelist.basic());
    }

    @PostMapping("/pages/clean-more")
    String cleanMore(@RequestBody String html) {
        Whitelist allowed = Whitelist.relaxed().addTags("section");
        return new Cleaner(allowed).clean(Jsoup.parse(html)).body().html();
    }

    @PostMapping("/pages/clean-newer")
    boolean cleanNewer(@RequestBody String html) {
        return Jsoup.isValid(html, Safelist.basic());
    }

    @PostMapping("/pages/title")
    String title(@RequestBody String html) {
        return Jsoup.parse(html).title();
    }

    @PostMapping("/pages/links")
    List<String> links(@RequestBody String html) {
        return Jsoup.parse(html).select("a[href]").eachAttr("href");
    }

    @PostMapping("/pages/text")
    String text(@RequestBody String html) {
        StringBuilder text = new StringBuilder();
        NodeTraversor.traverse(new TextVisitor(text), Jsoup.parse(html));
        return text.toString();
    }

    @PostMapping("/pages/parents")
    int parents(@RequestBody String html) {
        return Jsoup.parse(html).body().parents().size();
    }

    @PostMapping("/pages/fragment")
    String fragment(@RequestBody String html) {
        Element box = new Element("div");
        box.appendChild(new TextNode(html));
        return box.outerHtml();
    }

    @GetMapping("/pages/fetch")
    String fetch() throws IOException {
        Request request = new Request.Builder().url("http://localhost/").build();
        try (Response response = client.newCall(request).execute()) {
            return response.code() + response.body().string();
        }
    }

    @PostMapping("/pages/send")
    int send(@RequestBody String json) throws IOException {
        Request request = new Request.Builder().url("http://localhost/").post(okhttp3.RequestBody.create(JSON, json)).build();
        return client.newCall(request).execute().code();
    }

    @GetMapping("/pages/host")
    String host(@RequestParam String url) {
        return HttpUrl.parse(url).host();
    }

    @GetMapping("/pages/login")
    String login() {
        return Credentials.basic("user", "word");
    }

    @GetMapping("/pages/tls")
    void tls(javax.net.ssl.SSLSocketFactory sockets) {
        new OkHttpClient.Builder().sslSocketFactory(sockets).build();
    }

    @PostMapping("/pages/zip")
    String zip(InputStream body) throws IOException {
        ZipArchiveInputStream zip = new ZipArchiveInputStream(body);
        ZipArchiveEntry first = zip.getNextZipEntry();
        return first.getName();
    }

    @PostMapping("/pages/tar")
    long tar(InputStream body) throws IOException {
        TarArchiveInputStream tar = new TarArchiveInputStream(body);
        TarArchiveEntry first = (TarArchiveEntry) tar.getNextEntry();
        return first.getSize();
    }

    static class Agent implements Interceptor {
        @Override
        public Response intercept(Chain chain) throws IOException {
            return chain.proceed(chain.request().newBuilder().header("User-Agent", "bench").build());
        }
    }

    static class TextVisitor implements NodeVisitor {
        private final StringBuilder text;

        TextVisitor(StringBuilder text) {
            this.text = text;
        }

        @Override
        public void head(Node node, int depth) {
            if (node instanceof TextNode) {
                text.append(((TextNode) node).text());
            }
        }

        @Override
        public void tail(Node node, int depth) {
        }
    }
}
