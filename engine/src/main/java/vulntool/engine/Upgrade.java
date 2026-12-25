package vulntool.engine;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;

/**
 * One change to the build that fixes one or more Findings.
 *
 * @param id what a Finding refers to
 * @param after id of the upgrade to do before this one, or null
 * @param packages moved together, because they are released together
 * @param published null if it could not be checked that the new version exists
 * @param declared whether the project declares any of them itself, or null if that is not known
 * @param fixes ranks of the Findings it fixes
 * @param stillAffectedBy advisories for the new version, or null if that could not be checked
 * @param how what to do
 * @param maven what to add to pom.xml, or null if there is nothing to add or the project uses Gradle
 * @param gradle what to add to build.gradle, or null if there is nothing to add or the project uses Maven
 * @param codeCheck what it breaks, or null until that has been looked for
 */
record Upgrade(
        int id,
        Integer after,
        List<String> packages,
        String from,
        String to,
        Boolean published,
        boolean newMajorVersion,
        Boolean declared,
        List<Integer> fixes,
        List<String> stillAffectedBy,
        String how,
        @JsonInclude(JsonInclude.Include.NON_NULL) String maven,
        @JsonInclude(JsonInclude.Include.NON_NULL) String gradle,
        CodeCheck codeCheck) {
    Upgrade numbered(int newId, Integer newAfter) {
        String newHow = newAfter == null ? how : Instructions.afterSpringBoot(newAfter) + how;
        return new Upgrade(newId, newAfter, packages, from, to, published, newMajorVersion, declared, fixes,
                stillAffectedBy, newHow, maven, gradle, codeCheck);
    }

    Upgrade withCodeCheck(CodeCheck found) {
        return new Upgrade(id, after, packages, from, to, published, newMajorVersion, declared, fixes,
                stillAffectedBy, how, maven, gradle, found);
    }

    @JsonIgnore
    boolean isSpringBoot() {
        return packages.get(0).startsWith(Instructions.SPRING_BOOT + ":");
    }
}
