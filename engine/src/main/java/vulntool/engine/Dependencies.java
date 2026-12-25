package vulntool.engine;

import java.util.Set;

/**
 * What an application depends on.
 *
 * @param packages the Maven packages to check
 * @param gaps the dependencies that cannot be checked
 * @param buildTool null if that is not known
 * @param declared names of the packages the project declares itself, or null if that is not known
 */
record Dependencies(Set<MavenPackage> packages, Set<Gap> gaps, BuildTool buildTool, Set<String> declared) {
}
