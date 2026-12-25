package vulntool.engine;

/**
 * Something that could not be checked, so that it does not look clean.
 *
 * @param lookupFailed whether a data source failed, so that scanning again may help
 */
record Gap(String type, String name, String version, String reason, boolean lookupFailed) {
    static Gap ofPackage(String name, String version, String reason) {
        return new Gap("package", name, version, reason, false);
    }

    static Gap ofFailedLookup(String name, String version, String reason) {
        return new Gap("package", name, version, reason, true);
    }

    /** A whole source that failed. */
    static Gap ofSource(String name, String reason) {
        return new Gap("source", name, null, reason, true);
    }
}
