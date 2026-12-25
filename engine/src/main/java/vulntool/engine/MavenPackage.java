package vulntool.engine;

/** One dependency version of the application. */
record MavenPackage(String group, String artifact, String version) {
    String name() {
        return group + ":" + artifact;
    }

    MavenPackage at(String otherVersion) {
        return new MavenPackage(group, artifact, otherVersion);
    }

    String purl() {
        return "pkg:maven/" + group + "/" + artifact + "@" + version;
    }
}
