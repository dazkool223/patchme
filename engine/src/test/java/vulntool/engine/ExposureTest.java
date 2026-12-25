package vulntool.engine;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Whether the Endpoint of a Call path can be used without signing in, as far as obvious Spring Security rules show. */
class ExposureTest {
    private static final String IMPORTS = """
            package app;
            import org.springframework.web.bind.annotation.*;
            import org.springframework.context.annotation.*;
            import org.springframework.http.HttpMethod;
            import org.springframework.security.access.prepost.PreAuthorize;
            import org.springframework.security.config.annotation.web.builders.HttpSecurity;
            import org.springframework.security.web.SecurityFilterChain;
            import org.apache.commons.text.StringSubstitutor;
            """;

    @TempDir
    private Path dir;
    private RecordedSources sources;
    private TestJar jar;

    @BeforeEach
    void start() throws Exception {
        sources = new RecordedSources();
        jar = new TestJar(dir);
    }

    @AfterEach
    void stop() {
        sources.close();
    }

    /** The first rule that matches decides, as in Spring Security. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            /open/show      | Public    | /open/** permitAll, in app.Security.rules
            /open           | Public    | /open/** permitAll, in app.Security.rules
            /admin/show     | Protected | /admin/** hasRole, in app.Security.rules
            /items/{id}     | Public    | GET /items/* permitAll, in app.Security.rules
            /items/{id}/all | Protected | any request authenticated, in app.Security.rules
            /opened         | Protected | any request authenticated, in app.Security.rules
            """)
    void followsTheRuleForTheRoute(String route, String exposure, String reason) throws Exception {
        assertExposure(scan(endpoint(route) + rules("""
                rules.requestMatchers("/open/**", "/help").permitAll()
                     .requestMatchers("/admin/**").hasRole("ADMIN")
                     .requestMatchers(HttpMethod.POST, "/items/*").denyAll()
                     .requestMatchers(HttpMethod.GET, "/items/*").permitAll()
                     .anyRequest().authenticated()""")), exposure, reason);
    }

    @Test
    void doesNotKnowWhenARuleOnlyMatchesSomeRequestsOfTheRoute() throws Exception {
        assertExposure(scan(endpoint("/items/{id}") + rules("""
                rules.requestMatchers("/items/free").permitAll().anyRequest().authenticated()""")),
                "Unknown", "Different security rules apply to parts of the route");
    }

    @Test
    void knowsWhenEveryRuleThatCouldMatchSaysTheSame() throws Exception {
        assertExposure(scan(endpoint("/items/{id}") + rules("""
                rules.requestMatchers("/items/mine").hasRole("USER").anyRequest().authenticated()""")),
                "Protected", "any request authenticated, in app.Security.rules");
    }

    @Test
    void doesNotKnowWhenARouteHasPathsWithDifferentRules() throws Exception {
        assertExposure(scan("""
                @RestController class Web {
                    @GetMapping({"/open", "/closed"}) Object show() { return StringSubstitutor.createInterpolator(); }
                }
                """ + rules("rules.requestMatchers(\"/open\").permitAll().anyRequest().authenticated()")),
                "Unknown", "Different security rules apply to parts of the route");
    }

    /** What comes before the rule that cannot be read still counts, because the first match decides. */
    @ParameterizedTest
    @CsvSource({"/open, Public", "/other, Unknown"})
    void stopsAtARuleThatCannotBeRead(String route, String exposure) throws Exception {
        assertThat(scan(endpoint(route) + "class Paths { static String[] open() { return new String[] {\"/other\"}; } }\n"
                + rules("""
                rules.requestMatchers("/open").permitAll()
                     .requestMatchers(Paths.open()).permitAll()
                     .anyRequest().authenticated()""")).path("exposure").asText()).isEqualTo(exposure);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "if (System.getenv(\"OPEN\") != null) { rules.anyRequest().permitAll(); } else { rules.anyRequest().authenticated(); }",
            "rules.anyRequest().access(\"hasIpAddress('10.0.0.1')\")"})
    void doesNotKnowWhenARuleDependsOnSomethingElse(String rules) throws Exception {
        assertThat(scan(endpoint("/show") + rules(rules)).path("exposure").asText()).isEqualTo("Unknown");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "@Bean SecurityFilterChain other(HttpSecurity http) { return http.build(); }",
            "@Bean org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer open() { return null; }"})
    void doesNotKnowWhenMoreThanOneConfigurationDecides(String more) throws Exception {
        JsonNode reachability = scan(endpoint("/show") + rules("rules.anyRequest().authenticated()")
                + "@Configuration class More { " + more + " }");

        assertThat(reachability.path("exposure").asText()).isEqualTo("Unknown");
    }

    @Test
    void doesNotKnowWhenTheRulesOnlyApplyToSomePaths() throws Exception {
        assertThat(scan(endpoint("/show") + """
                @Configuration class Security {
                    @Bean SecurityFilterChain rules(HttpSecurity http) {
                        return http.securityMatcher("/api/**").authorizeHttpRequests(r -> r.anyRequest().authenticated()).build();
                    }
                }
                """).path("exposure").asText()).isEqualTo("Unknown");
    }

    @Test
    void doesNotKnowWhenTheRulesOnlyApplyInAProfile() throws Exception {
        assertThat(scan(endpoint("/show") + "@Profile(\"prod\") " + rules("rules.anyRequest().authenticated()"))
                .path("exposure").asText()).isEqualTo("Unknown");
    }

    /** The annotation may ask for more than the rule does. */
    @Test
    void doesNotCallAnEndpointPublicWhenItHasASecurityAnnotation() throws Exception {
        assertExposure(scan("@PreAuthorize(\"hasRole('ADMIN')\") " + endpoint("/show") + rules("rules.anyRequest().permitAll()")),
                "Unknown", "The rules permit everyone, but the endpoint has a security annotation of its own");
    }

    @Test
    void knowsThatSpringBootProtectsEverythingByDefault() throws Exception {
        assertExposure(scan(endpoint("/show")), "Protected",
                "Spring Boot asks for a login everywhere, because the application has no rules of its own");
    }

    @Test
    void doesNotKnowWhenTheApplicationTurnsTheDefaultOff() throws Exception {
        assertThat(scan(endpoint("/show") + """
                @Configuration class Off {
                    Class<?> off = org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration.class;
                }
                """).path("exposure").asText()).isEqualTo("Unknown");
    }

    /** Something else may protect it, such as a gateway or a filter. */
    @Test
    void doesNotKnowWithoutSpringSecurity() throws Exception {
        JsonNode reachability = report("""
                package app;
                import org.springframework.web.bind.annotation.*;
                import org.apache.commons.text.StringSubstitutor;
                """ + endpoint("/show"));

        assertExposure(reachability, "Unknown", "The application does not use Spring Security");
    }

    /** Otherwise a report could show a protected Endpoint while an open one reaches the same method. */
    @Test
    void showsTheMostExposedEndpoint() throws Exception {
        JsonNode reachability = scan("""
                @RestController class Web {
                    @GetMapping("/admin") Object admin() { return StringSubstitutor.createInterpolator(); }
                    @GetMapping("/open") Object open() { return StringSubstitutor.createInterpolator(); }
                }
                """ + rules("rules.requestMatchers(\"/open\").permitAll().anyRequest().authenticated()"));

        assertThat(reachability.path("endpoint").asText()).isEqualTo("GET /open");
        assertThat(reachability.path("exposure").asText()).isEqualTo("Public");
    }

    private static String endpoint(String route) {
        return """
                @RestController class Web {
                    @GetMapping("%s") Object show() { return StringSubstitutor.createInterpolator(); }
                }
                """.formatted(route);
    }

    private static String rules(String rules) {
        return """
                @Configuration class Security {
                    @Bean SecurityFilterChain rules(HttpSecurity http) {
                        return http.csrf(c -> { }).authorizeHttpRequests(rules -> { %s; }).build();
                    }
                }
                """.formatted(rules);
    }

    private static void assertExposure(JsonNode reachability, String exposure, String reason) {
        assertThat(reachability.path("verdict").asText()).as(reachability.toString()).isEqualTo("Reachable");
        assertThat(reachability.path("exposure").asText()).as(reachability.toString()).isEqualTo(exposure);
        assertThat(reachability.path("exposureReason").asText()).isEqualTo(reason);
    }

    private JsonNode scan(String application) throws Exception {
        jar.library("spring-security-6.2.0.jar", """
                package org.springframework.security.config.annotation.web.builders;
                import org.springframework.security.config.Customizer;
                public class HttpSecurity {
                    public HttpSecurity csrf(Customizer<Object> csrf) { return this; }
                    public HttpSecurity securityMatcher(String... paths) { return this; }
                    public HttpSecurity authorizeHttpRequests(Customizer<Rules> rules) { return this; }
                    public org.springframework.security.web.SecurityFilterChain build() { return null; }
                    public static class Rules {
                        public Rule requestMatchers(String... paths) { return null; }
                        public Rule requestMatchers(org.springframework.http.HttpMethod method, String... paths) { return null; }
                        public Rule anyRequest() { return null; }
                    }
                    public static class Rule {
                        public Rules permitAll() { return null; }
                        public Rules denyAll() { return null; }
                        public Rules authenticated() { return null; }
                        public Rules hasRole(String role) { return null; }
                        public Rules access(String expression) { return null; }
                    }
                }
                """,
                "package org.springframework.security.config; public interface Customizer<T> { void customize(T t); }",
                "package org.springframework.security.web; public interface SecurityFilterChain { }",
                "package org.springframework.http; public class HttpMethod {"
                        + " public static final HttpMethod GET = null; public static final HttpMethod POST = null; }",
                "package org.springframework.security.config.annotation.web.configuration;"
                        + " public interface WebSecurityCustomizer { }",
                "package org.springframework.boot.autoconfigure.security.servlet; public class SecurityAutoConfiguration { }",
                "package org.springframework.security.access.prepost;\n"
                        + "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)\n"
                        + "public @interface PreAuthorize { String value(); }");
        return report(IMPORTS + application);
    }

    private JsonNode report(String application) throws Exception {
        String report = new Engine(sources.sources()).analyze(jar.build(application));
        return new ObjectMapper().readTree(report).path("findings").get(0).path("reachability");
    }
}
