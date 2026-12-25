package vulntool.engine;

import java.lang.ref.SoftReference;
import java.net.URI;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Downloads libraries. Use one for a whole scan, so that no library is downloaded twice while there is memory. */
final class MavenCentral {
    private final JsonHttp http = new JsonHttp("Maven Central");
    private final URI root;
    private final Map<MavenPackage, SoftReference<byte[]>> jars = new ConcurrentHashMap<>();

    MavenCentral(URI root) {
        this.root = root;
    }

    /**
     * Null if it is not there.
     *
     * @throws JsonHttp.LookupException if it cannot be downloaded
     */
    byte[] jarOf(MavenPackage library) {
        byte[][] found = new byte[1][];
        jars.compute(library, (key, known) -> {
            found[0] = known == null ? null : known.get();
            if (found[0] != null) {
                return known;
            }
            found[0] = http.download(URI.create(root + "/" + library.group().replace('.', '/') + "/" + library.artifact()
                    + "/" + library.version() + "/" + library.artifact() + "-" + library.version() + ".jar"));
            return found[0] == null ? null : new SoftReference<>(found[0]);
        });
        return found[0];
    }
}
