package vulntool.engine;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

/** Reads the little that is needed from a pom.xml. */
final class Pom {
    private static final Pattern PROPERTY = Pattern.compile("\\$\\{([^}]+)}");
    private static final int MOST_REFERENCES = 5;

    private Pom() {
    }

    /** @param isList whether it is another list of versions to include */
    record Managed(MavenPackage dependency, boolean isList) {
    }

    /** Names of the packages it declares as dependencies, or null if it cannot be read. */
    static Set<String> declaredIn(byte[] pom) {
        Element project = read(pom);
        return project == null ? null : children(child(project, "dependencies")).stream()
                .map(dependency -> text(dependency, "groupId") + ":" + text(dependency, "artifactId")).collect(Collectors.toSet());
    }

    /** The versions it sets for others, or null if it cannot be read. Without those it takes from its parent. */
    static List<Managed> managedIn(byte[] pom) {
        Element project = read(pom);
        if (project == null) {
            return null;
        }
        Map<String, String> properties = new HashMap<>();
        children(child(project, "properties")).forEach(p -> properties.put(p.getTagName(), p.getTextContent().trim()));
        Element parent = child(project, "parent");
        for (String name : List.of("groupId", "version")) {
            String own = text(project, name);
            properties.put("project." + name, own.isEmpty() && parent != null ? text(parent, name) : own);
        }
        Element management = child(project, "dependencyManagement");
        List<Managed> managed = new ArrayList<>();
        for (Element dependency : children(management == null ? null : child(management, "dependencies"))) {
            String version = resolved(text(dependency, "version"), properties);
            // A test JAR has the name of the library it tests.
            boolean isOther = !text(dependency, "classifier").isEmpty() || text(dependency, "type").equals("test-jar");
            if (!version.contains("${") && !version.isEmpty() && !isOther) {
                managed.add(new Managed(new MavenPackage(resolved(text(dependency, "groupId"), properties),
                        resolved(text(dependency, "artifactId"), properties), version),
                        text(dependency, "scope").equals("import")));
            }
        }
        return managed;
    }

    private static String resolved(String text, Map<String, String> properties) {
        // A property can refer to another one, and in a broken file to itself.
        for (int i = 0; i < MOST_REFERENCES && text.contains("${"); i++) {
            text = PROPERTY.matcher(text).replaceAll(
                    p -> Matcher.quoteReplacement(properties.getOrDefault(p.group(1), p.group())));
        }
        return text;
    }

    /** Null if it is not XML. */
    private static Element read(byte[] pom) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            // The file can come from anywhere, so it must not be able to load other files or addresses.
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(null);
            return builder.parse(new ByteArrayInputStream(pom)).getDocumentElement();
        } catch (SAXException | IOException | ParserConfigurationException e) {
            return null;
        }
    }

    /** @param parent can be null, and then there are none */
    private static List<Element> children(Element parent) {
        List<Element> children = new ArrayList<>();
        for (Node n = parent == null ? null : parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element element) {
                children.add(element);
            }
        }
        return children;
    }

    private static String text(Element parent, String name) {
        Element child = child(parent, name);
        return child == null ? "" : child.getTextContent().trim();
    }

    private static Element child(Element parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element element && element.getTagName().equals(name)) {
                return element;
            }
        }
        return null;
    }
}
