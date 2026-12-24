package vulntool.engine;

/**
 * How much of a JAR may be read, so that a hostile one cannot exhaust the machine.
 *
 * @param unpackedBytes for everything read out of the JAR and its libraries together
 * @param libraryBytes for one library, which is held in memory
 * @param entries for one archive
 */
record Limits(long unpackedBytes, long libraryBytes, int entries) {
    static final Limits DEFAULT = new Limits(4L << 30, 256L << 20, 200_000);
}
