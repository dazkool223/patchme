package vulntool.engine;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/** Asks deps.dev (https://deps.dev) which packages have been published. */
final class DepsDevClient {
    private final JsonHttp http = new JsonHttp("deps.dev");
    private final URI baseUrl;

    DepsDevClient(URI baseUrl) {
        this.baseUrl = baseUrl;
    }

    /** Every published version of a package, or null if deps.dev does not know it. */
    List<String> versionsOf(String packageName) {
        JsonNode response = http.find(URI.create(baseUrl + "/systems/maven/packages/" + encode(packageName)));
        if (response == null) {
            return null;
        }
        List<String> versions = new ArrayList<>();
        response.path("versions").forEach(v -> versions.add(v.at("/versionKey/version").asText()));
        return versions;
    }

    /** Which packages a JAR can be, from its checksum. */
    List<MavenPackage> packagesWithSha1(byte[] sha1) {
        String hash = encode(Base64.getEncoder().encodeToString(sha1));
        JsonNode response = http.find(URI.create(baseUrl + "/query?hash.type=SHA1&hash.value=" + hash));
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

    private static String encode(String part) {
        return URLEncoder.encode(part, StandardCharsets.UTF_8);
    }
}
