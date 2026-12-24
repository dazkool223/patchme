package vulntool.engine;

import java.util.Set;

/**
 * What an application depends on.
 *
 * @param packages the Maven packages to check
 * @param gaps the dependencies that cannot be checked
 */
record Dependencies(Set<MavenPackage> packages, Set<Gap> gaps) {
}
