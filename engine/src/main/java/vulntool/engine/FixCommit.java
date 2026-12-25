package vulntool.engine;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads which Java methods a commit changed from its diff. */
final class FixCommit {
    private static final Pattern FILE = Pattern.compile("diff --git a/.* b/(.*)\\.java");
    private static final Pattern METHOD = Pattern.compile(
            "(?:@\\w+\\s+)*(?:(?:public|protected|private|static|final|abstract|synchronized|native|default)\\s+)*"
                    + "(?:<[^(]*>\\s+)?[\\w.]+(?:<[^(]*>)?(?:\\[])*\\s+(\\w+)\\s*\\(.*");
    private static final Pattern CONSTRUCTOR =
            Pattern.compile("(?:(?:public|protected|private)\\s+)?([A-Z]\\w*)\\s*\\([^;]*");
    private static final Pattern STATEMENT =
            Pattern.compile("(?:return|new|else|throw|if|for|while|switch|catch|assert|case|yield)\\b.*");
    /** No declaration is this long, and the patterns are slow on such lines. */
    private static final int LONGEST_LINE = 400;

    private FixCommit() {
    }

    /**
     * @param sourceFile path in the repository, without .java
     * @param method its name; that of a constructor is the name of its class
     */
    record Change(String sourceFile, String method) {
    }

    static Set<Change> changesIn(String diff) {
        Set<Change> changes = new LinkedHashSet<>();
        String file = null;
        String method = null;
        boolean inHunk = false;
        for (String line : diff.lines().toList()) {
            if (line.startsWith("diff --git ")) {
                Matcher java = FILE.matcher(line);
                file = java.matches() ? java.group(1) : null;
                inHunk = false;
            } else if (file != null && line.startsWith("@@")) {
                // After the second @@ is the declaration that the hunk starts in.
                method = methodDeclaredIn(line.substring(line.indexOf("@@", 2) + 2));
                inHunk = true;
            } else if (inHunk && !line.isEmpty()) {
                String code = line.substring(1).strip();
                String declared = methodDeclaredIn(code);
                method = declared != null ? declared : method;
                if (line.charAt(0) != ' ' && method != null && !code.isEmpty() && !isComment(code)) {
                    changes.add(new Change(file, method));
                }
            }
        }
        return changes;
    }

    private static boolean isComment(String code) {
        return code.startsWith("*") || code.startsWith("/") || code.startsWith("@");
    }

    private static String methodDeclaredIn(String line) {
        String code = line.strip();
        if (code.length() > LONGEST_LINE || STATEMENT.matcher(code).matches()) {
            return null;
        }
        Matcher method = METHOD.matcher(code);
        if (method.matches() && (!code.endsWith(";") || code.startsWith("p"))) {
            return method.group(1);
        }
        Matcher constructor = CONSTRUCTOR.matcher(code);
        return constructor.matches() ? constructor.group(1) : null;
    }
}
