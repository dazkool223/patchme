package vulntool.engine;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

/** Reads the little that is needed from a pom.xml. */
final class Pom {
    private Pom() {
    }

    /** Names of the packages it declares as dependencies, or null if it cannot be read. */
    static Set<String> declaredIn(byte[] pom) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            // The file can come from anywhere, so it must not be able to load other files or addresses.
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            var builder = factory.newDocumentBuilder();
            builder.setErrorHandler(null);
            Set<String> names = new HashSet<>();
            Element dependencies = child(builder.parse(new ByteArrayInputStream(pom)).getDocumentElement(), "dependencies");
            for (Node n = dependencies == null ? null : dependencies.getFirstChild(); n != null; n = n.getNextSibling()) {
                if (n instanceof Element dependency) {
                    names.add(text(dependency, "groupId") + ":" + text(dependency, "artifactId"));
                }
            }
            return names;
        } catch (SAXException | IOException | ParserConfigurationException e) {
            return null;
        }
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
