package vulntool.engine;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.LookupSwitchInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TableSwitchInsnNode;
import vulntool.engine.Exposure.Level;

/**
 * Reads the Spring Security rules of an application if they are a plain list in one configuration. This is not a full
 * analysis: whatever is not known to be simple gives Unknown.
 */
final class SecurityRules {
    private static final String SECURITY = "org/springframework/security/";
    private static final String HTTP = SECURITY + "config/annotation/web/builders/HttpSecurity";
    private static final String CHAIN = SECURITY + "web/SecurityFilterChain";
    private static final String REACTIVE_CHAIN = SECURITY + "web/server/SecurityWebFilterChain";
    private static final String HTTP_METHOD = "org/springframework/http/HttpMethod";
    /** With any of these, the rules are not the whole story. */
    private static final List<String> MORE_CONFIGURATION = List.of(
            SECURITY + "config/annotation/web/configuration/WebSecurityCustomizer",
            SECURITY + "config/annotation/web/configuration/WebSecurityConfigurerAdapter",
            SECURITY + "config/annotation/web/builders/WebSecurity",
            "org/springframework/web/servlet/config/annotation/PathMatchConfigurer");
    /** Others can mean that the configuration is only used sometimes. */
    private static final Set<String> PLAIN_ANNOTATIONS = Set.of(
            "Bean", "Configuration", "EnableWebSecurity", "EnableMethodSecurity", "EnableGlobalMethodSecurity", "Order");
    /** Calls on HttpSecurity that do not change who may use which path. */
    private static final Set<String> HARMLESS = Set.of("csrf", "cors", "httpBasic", "formLogin", "oauth2Login",
            "oauth2Client", "oauth2ResourceServer", "saml2Login", "logout", "sessionManagement", "headers",
            "exceptionHandling", "addFilter", "addFilterBefore", "addFilterAfter", "addFilterAt", "authenticationProvider",
            "authenticationManager", "userDetailsService", "anonymous", "rememberMe", "requestCache", "securityContext",
            "build");
    private static final Set<String> MATCHERS = Set.of("requestMatchers", "antMatchers", "mvcMatchers");
    private static final Set<String> PUBLIC = Set.of("permitAll", "anonymous");
    private static final Set<String> PROTECTED = Set.of("authenticated", "fullyAuthenticated", "rememberMe", "denyAll",
            "hasRole", "hasAnyRole", "hasAuthority", "hasAnyAuthority");
    /** Instructions that only move values for a call. */
    private static final Set<Integer> PLAIN = Set.of(Opcodes.ALOAD, Opcodes.DUP, Opcodes.POP, Opcodes.ICONST_0,
            Opcodes.ICONST_1, Opcodes.ICONST_2, Opcodes.ICONST_3, Opcodes.ICONST_4, Opcodes.ICONST_5, Opcodes.BIPUSH,
            Opcodes.SIPUSH, Opcodes.ANEWARRAY, Opcodes.CHECKCAST, Opcodes.RETURN, Opcodes.ARETURN);

    /**
     * @param verb null for all
     * @param path null for every request
     * @param level Unknown if the rule could not be read
     */
    private record Rule(String verb, String path, Level level, String text) {
    }

    private enum Match { NO, SOME, ALL }

    private final List<Rule> rules;
    /** The answer for every Endpoint, or null if the rules decide. */
    private final Exposure all;

    private SecurityRules(List<Rule> rules, Exposure all) {
        this.rules = rules;
        this.all = all;
    }

    static SecurityRules in(AppCode code) {
        if (!code.hasLibraryClass(HTTP) || !code.hasLibraryClass(CHAIN)) {
            return forAll(Exposure.unknown("The application does not use Spring Security"));
        }
        if (MORE_CONFIGURATION.stream().anyMatch(code::mentionsOutsideSpring)) {
            return forAll(Exposure.unknown("The security configuration has more than a list of rules"));
        }
        if (!code.mentionsOutsideSpring(CHAIN) && !code.mentionsOutsideSpring(REACTIVE_CHAIN)) {
            return forAll(code.usesSpringBootSecurity()
                    ? new Exposure(Level.PROTECTED,
                            "Spring Boot asks for a login everywhere, because the application has no rules of its own")
                    : Exposure.unknown("The security configuration of Spring Boot is not used"));
        }
        List<SecurityRules> found = new ArrayList<>();
        for (ClassNode type : code.securityClasses()) {
            for (MethodNode method : type.methods) {
                if (method.desc.endsWith(")L" + CHAIN + ";") || method.desc.endsWith(")L" + REACTIVE_CHAIN + ";")) {
                    found.add(read(type, method));
                }
            }
        }
        return found.size() == 1 ? found.get(0) : forAll(Exposure.unknown(found.isEmpty()
                ? "The security rules were not found" : "There is more than one security configuration"));
    }

    private static SecurityRules forAll(Exposure exposure) {
        return new SecurityRules(List.of(), exposure);
    }

    /** For a route with several paths or methods, what they all have in common. */
    Exposure of(Endpoint endpoint) {
        Exposure exposure = all;
        if (exposure == null) {
            // The path of a functional route is not known.
            List<String> paths = endpoint.paths().isEmpty() ? List.of("/**") : endpoint.paths();
            List<String> verbs = endpoint.verbs().isEmpty() ? List.of("ANY") : endpoint.verbs();
            for (String path : paths) {
                for (String verb : verbs) {
                    Exposure next = of(verb, path);
                    exposure = exposure == null || exposure.level() == next.level() ? next : differs();
                }
            }
        }
        if (exposure.level() == Level.PUBLIC && endpoint.hasSecurityAnnotation()) {
            return Exposure.unknown("The rules permit everyone, but the endpoint has a security annotation of its own");
        }
        return exposure;
    }

    private static Exposure differs() {
        return Exposure.unknown("Different security rules apply to parts of the route");
    }

    /** The first rule that matches a request decides, so what matters are all rules up to one that always matches. */
    private Exposure of(String verb, String path) {
        Set<Level> levels = new HashSet<>();
        for (Rule rule : rules) {
            Match match = match(rule, verb, path);
            if (match == Match.NO) {
                continue;
            }
            levels.add(rule.level());
            if (rule.level() == Level.UNKNOWN) {
                return Exposure.unknown(rule.text());
            }
            if (match == Match.ALL) {
                return levels.size() == 1 ? new Exposure(rule.level(), rule.text()) : differs();
            }
        }
        return Exposure.unknown("No security rule covers the route");
    }

    private static Match match(Rule rule, String verb, String path) {
        Match byPath = rule.path() == null ? Match.ALL : match(rule.path(), path);
        if (byPath == Match.NO || rule.verb() == null || rule.verb().equals(verb)) {
            return byPath;
        }
        return verb.equals("ANY") ? Match.SOME : Match.NO;
    }

    /** Whether a pattern of a rule matches the requests that a route handles. */
    private static Match match(String pattern, String route) {
        if (!pattern.startsWith("/")) {
            return Match.SOME;
        }
        String[] wanted = pattern.split("/", -1);
        String[] actual = route.split("/", -1);
        Match match = Match.ALL;
        for (int i = 1; i < wanted.length; i++) {
            if (wanted[i].equals("**")) {
                return i == wanted.length - 1 ? match : Match.SOME;
            }
            if (i >= actual.length) {
                return Match.NO;
            }
            if (actual[i].contains("**") || actual[i].startsWith("{*")) {
                return Match.SOME;
            }
            boolean anything = wanted[i].equals("*") || wanted[i].matches("\\{\\w+}");
            if (anything && !actual[i].isEmpty()) {
                continue;
            }
            if (isPattern(wanted[i]) || isPattern(actual[i])) {
                match = Match.SOME;
            } else if (!wanted[i].equals(actual[i])) {
                return Match.NO;
            }
        }
        if (actual.length > wanted.length) {
            return actual[wanted.length].contains("**") || actual[wanted.length].startsWith("{*") ? Match.SOME : Match.NO;
        }
        return match;
    }

    private static boolean isPattern(String segment) {
        return segment.matches(".*[*?{$].*");
    }

    private static SecurityRules read(ClassNode type, MethodNode chain) {
        String where = ", in " + type.name.replace('/', '.') + "." + chain.name;
        boolean isAlwaysUsed = type.outerClass == null && !type.name.contains("$") && annotations(chain).contains("Bean")
                && PLAIN_ANNOTATIONS.containsAll(annotations(chain))
                && PLAIN_ANNOTATIONS.containsAll(annotations(type.visibleAnnotations).toList());
        if (!isAlwaysUsed) {
            return forAll(Exposure.unknown("The security rules may not always be used" + where));
        }
        MethodNode rules = null;
        Handle lambda = null;
        boolean isSimple = !hasBranches(chain);
        for (AbstractInsnNode step : chain.instructions) {
            if (step instanceof InvokeDynamicInsnNode dynamic) {
                lambda = Stream.of(dynamic.bsmArgs).filter(Handle.class::isInstance).map(Handle.class::cast)
                        .findFirst().orElse(null);
            } else if (step instanceof MethodInsnNode call) {
                if (call.owner.equals(HTTP) && Set.of("authorizeHttpRequests", "authorizeRequests").contains(call.name)) {
                    isSimple &= rules == null && lambda != null && call.getPrevious() instanceof InvokeDynamicInsnNode;
                    rules = lambda == null ? null : methodOf(type, lambda);
                    isSimple &= rules != null;
                } else {
                    isSimple &= call.owner.equals(HTTP) ? HARMLESS.contains(call.name) : !call.desc.contains(HTTP + ";)")
                            && !call.desc.contains("(L" + HTTP);
                }
            }
        }
        if (!isSimple || rules == null || hasBranches(rules)) {
            return forAll(Exposure.unknown("The security configuration is not a plain list of rules" + where));
        }
        return new SecurityRules(rulesIn(rules, where), null);
    }

    private static MethodNode methodOf(ClassNode type, Handle lambda) {
        return !lambda.getOwner().equals(type.name) ? null : type.methods.stream()
                .filter(m -> m.name.equals(lambda.getName()) && m.desc.equals(lambda.getDesc())).findFirst().orElse(null);
    }

    private static Set<String> annotations(MethodNode method) {
        return new HashSet<>(annotations(method.visibleAnnotations).toList());
    }

    private static Stream<String> annotations(List<AnnotationNode> annotations) {
        return annotations == null ? Stream.empty()
                : annotations.stream().map(a -> a.desc.substring(a.desc.lastIndexOf('/') + 1, a.desc.length() - 1));
    }

    private static boolean hasBranches(MethodNode method) {
        for (AbstractInsnNode step : method.instructions) {
            if (step instanceof JumpInsnNode || step instanceof TableSwitchInsnNode || step instanceof LookupSwitchInsnNode) {
                return true;
            }
        }
        return !method.tryCatchBlocks.isEmpty();
    }

    /** In order. Ends with an Unknown one for every request if there is something that cannot be read. */
    private static List<Rule> rulesIn(MethodNode method, String where) {
        List<Rule> rules = new ArrayList<>();
        Rule unreadable = new Rule(null, null, Level.UNKNOWN, "A security rule could not be read" + where);
        List<String> texts = new ArrayList<>();
        int stored = 0;
        String verb = null;
        // Paths of the matcher that waits for who may use it. Null in it stands for every request.
        List<String> paths = null;
        for (AbstractInsnNode step : method.instructions) {
            if (step.getOpcode() < 0 || PLAIN.contains(step.getOpcode())) {
                continue;
            }
            if (step.getOpcode() == Opcodes.AASTORE) {
                stored++;
            } else if (step instanceof LdcInsnNode constant && constant.cst instanceof String text) {
                texts.add(text);
            } else if (step instanceof FieldInsnNode field && field.getOpcode() == Opcodes.GETSTATIC
                    && field.owner.equals(HTTP_METHOD)) {
                verb = field.name;
            } else if (step instanceof MethodInsnNode call && call.owner.startsWith(SECURITY)) {
                if (paths == null && call.name.equals("anyRequest")) {
                    paths = new ArrayList<>();
                    paths.add(null);
                } else if (paths == null && MATCHERS.contains(call.name)) {
                    boolean takesPaths = call.desc.contains("([Ljava/lang/String;)")
                            || call.desc.contains("(L" + HTTP_METHOD + ";[Ljava/lang/String;)");
                    boolean takesVerbOnly = call.desc.contains("(L" + HTTP_METHOD + ";)");
                    if (takesPaths && !texts.isEmpty() && stored == texts.size()
                            && (verb != null) == call.desc.contains(HTTP_METHOD)) {
                        paths = new ArrayList<>(texts);
                    } else if (takesVerbOnly && verb != null) {
                        paths = new ArrayList<>();
                        paths.add(null);
                    } else {
                        return with(rules, unreadable);
                    }
                    texts.clear();
                    stored = 0;
                    continue;
                } else if (paths != null && (PUBLIC.contains(call.name) || PROTECTED.contains(call.name))) {
                    for (String path : paths) {
                        rules.add(new Rule(verb, path, PUBLIC.contains(call.name) ? Level.PUBLIC : Level.PROTECTED,
                                (verb == null ? "" : verb + " ") + (path == null ? "any request" : path) + " " + call.name
                                        + where));
                    }
                    paths = null;
                    verb = null;
                } else {
                    return with(rules, unreadable);
                }
                texts.clear();
                stored = 0;
            } else {
                return with(rules, unreadable);
            }
        }
        return rules;
    }

    private static List<Rule> with(List<Rule> rules, Rule last) {
        rules.add(last);
        return rules;
    }
}
