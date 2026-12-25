package vulntool.engine;

import java.util.List;

/** Words an upgrade for the build tool in use. */
final class Instructions {
    static final String SPRING_BOOT = "org.springframework.boot";

    private Instructions() {
    }

    static String afterSpringBoot(int upgrade) {
        return "Do upgrade " + upgrade + " (Spring Boot) first and scan again, because it may already fix this. "
                + "If it does not: ";
    }

    static String how(List<MavenPackage> packages, Boolean declared, String to, boolean published, BuildTool tool) {
        StringBuilder how = new StringBuilder(change(packages, declared, to, tool));
        if (!published) {
            how.append(" It could not be checked that version ").append(to).append(" was published.");
        }
        List<String> from = minor(packages.get(0).version());
        if (!from.get(0).equals(minor(to).get(0))) {
            how.append(" This is a new major version, which can need changes to your code.");
        } else if (!from.equals(minor(to))) {
            how.append(" This is more than a patch release, so test the application afterwards.");
        }
        return how.toString();
    }

    /** The first two numbers of a version. */
    private static List<String> minor(String version) {
        return List.of(version.split("[.-]")).stream().limit(2).toList();
    }

    /** @param tool null if it is not known, and then the words fit both */
    private static String change(List<MavenPackage> packages, Boolean declared, String to, BuildTool tool) {
        if (packages.get(0).group().equals(SPRING_BOOT)) {
            return "Raise the Spring Boot version of the project to " + to + "."
                    + (tool == BuildTool.GRADLE ? "" : " In Maven that is the version of spring-boot-starter-parent, "
                            + "or of the spring-boot-dependencies import.")
                    + (tool == BuildTool.MAVEN ? "" : " In Gradle that is the version of the "
                            + "org.springframework.boot plugin.")
                    + " This also moves the libraries Spring Boot manages, so do it first and scan again.";
        }
        String file = tool == BuildTool.MAVEN ? "pom.xml"
                : tool == BuildTool.GRADLE ? "build.gradle" : "pom.xml (Maven) or build.gradle (Gradle)";
        if (declared == null) {
            return "Add this to " + file + ". If you already give the version there, change it to " + to + " instead.";
        }
        return declared
                ? "You declare this yourself. If " + file + " gives it a version, change that to " + to
                        + ". Otherwise add this, which overrides the version it inherits."
                : "You do not declare this yourself. Add this to " + file + " to override the version that your other "
                        + "dependencies bring in.";
    }

    /** Null for Spring Boot, which is raised as a whole. */
    static String maven(List<MavenPackage> packages, String to) {
        if (packages.get(0).group().equals(SPRING_BOOT)) {
            return null;
        }
        StringBuilder xml = new StringBuilder("<dependencyManagement>\n  <dependencies>\n");
        for (MavenPackage p : packages) {
            xml.append("    <dependency>\n")
                    .append("      <groupId>").append(p.group()).append("</groupId>\n")
                    .append("      <artifactId>").append(p.artifact()).append("</artifactId>\n")
                    .append("      <version>").append(to).append("</version>\n")
                    .append("    </dependency>\n");
        }
        return xml.append("  </dependencies>\n</dependencyManagement>").toString();
    }

    /**
     * Declares the libraries, in words that both Gradle languages accept. A constraint would say it better, but
     * Spring's dependency-management plugin ignores constraints, and resolutionStrategy.force too, without a word.
     * Null for Spring Boot.
     */
    static String gradle(List<MavenPackage> packages, String to) {
        if (packages.get(0).group().equals(SPRING_BOOT)) {
            return null;
        }
        StringBuilder script = new StringBuilder("dependencies {\n");
        packages.forEach(p -> script.append("    implementation(\"").append(p.name()).append(':').append(to)
                .append("\")\n"));
        return script.append("}").toString();
    }
}
