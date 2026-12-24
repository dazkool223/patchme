package vulntool.engine;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/** Finds which published packages a JAR is, from its checksum, in deps.dev (https://deps.dev). */
final class DepsDevClient {
    private final JsonHttp http = new JsonHttp("deps.dev");
    private final URI queryUrl;

    DepsDevClient(URI queryUrl) {
        this.queryUrl = queryUrl;
    }

    List<MavenPackage> packagesWithSha1(byte[] sha1) {
        String hash = URLEncoder.encode(Base64.getEncoder().encodeToString(sha1), StandardCharsets.UTF_8);
        JsonNode response = http.find(URI.create(queryUrl + "?hash.type=SHA1&hash.value=" + hash));
        List<MavenPackage> packages = new ArrayList<>();
        if (response != null) {
            for (JsonNode result : response.path("results")) {
                JsonNode key = result.at("/version/versionKey");
                String[] name = key.path("name").asText().split(":");
                if ("MAVEN".equals(key.path("system").asText()) && name.length == 2) {
                    packages.add(new MavenPackage(name[0], name[1], key.path("version").asText()));
                }
            }
        }
        return packages;
    }
}
