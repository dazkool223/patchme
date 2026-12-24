package vulntool.engine;

/** One dependency version of the application. */
record MavenPackage(String group, String artifact, String version) {
    String name() {
        return group + ":" + artifact;
    }

    String purl() {
        return "pkg:maven/" + group + "/" + artifact + "@" + version;
    }
}
