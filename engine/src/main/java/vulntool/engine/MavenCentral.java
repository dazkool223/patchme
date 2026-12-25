package vulntool.engine;

import java.lang.ref.SoftReference;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Downloads libraries. Use one for a whole scan, so that no file is downloaded twice while there is memory. */
final class MavenCentral {
    private final JsonHttp http = new JsonHttp("Maven Central");
    private final URI root;
    private final Map<String, SoftReference<byte[]>> files = new ConcurrentHashMap<>();

    MavenCentral(URI root) {
        this.root = root;
    }

    /**
     * Null if it is not there.
     *
     * @throws JsonHttp.LookupException if it cannot be downloaded
     */
    byte[] jarOf(MavenPackage library) {
        return file(library, ".jar");
    }

    /**
     * Null if it is not there.
     *
     * @throws JsonHttp.LookupException if it cannot be downloaded
     */
    byte[] pomOf(MavenPackage library) {
        return file(library, ".pom");
    }

    private byte[] file(MavenPackage library, String ending) {
        String path = "/" + library.group().replace('.', '/') + "/" + library.artifact() + "/" + library.version() + "/"
                + library.artifact() + "-" + library.version() + ending;
        byte[][] found = new byte[1][];
        files.compute(path, (key, known) -> {
            found[0] = known == null ? null : known.get();
            if (found[0] != null) {
                return known;
            }
            found[0] = http.download(URI.create(root + path));
            return found[0] == null ? null : new SoftReference<>(found[0]);
        });
        return found[0];
    }
}
