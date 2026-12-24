package vulntool.engine;

/** Something that could not be checked, so that it does not look clean. */
record Gap(String type, String name, String version, String reason) {
    static Gap ofPackage(String name, String version, String reason) {
        return new Gap("package", name, version, reason);
    }

    static Gap ofSource(String name, String reason) {
        return new Gap("source", name, null, reason);
    }
}
