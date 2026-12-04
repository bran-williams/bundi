package com.branwilliams.bundi.gui.api.loader.template;

import com.branwilliams.bundi.gui.util.XmlUtils;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Template variables, including dotted paths into values, loops and conditions.
 */
public class TemplateEvaluatorTest {

    public record Item(String name, boolean hidden) {}

    public static class Bean {
        public final String field = "a field";

        public String getTitle() {
            return "a getter";
        }

        public boolean isReady() {
            return true;
        }
    }

    @Test
    public void testResolvesDottedPaths() {
        Map<String, Object> env = new HashMap<>();
        env.put("item", new Item("first", false));
        env.put("bean", new Bean());
        env.put("map", Map.of("key", "a value"));
        env.put("plain", 7);
        env.put("dotted.name", "stored whole");

        assertEquals("first", TemplateEvaluator.resolve("item.name", env), "a record component");
        assertEquals(false, TemplateEvaluator.resolve("item.hidden", env));
        assertEquals("a getter", TemplateEvaluator.resolve("bean.title", env));
        assertEquals(true, TemplateEvaluator.resolve("bean.ready", env), "an is-getter");
        assertEquals("a field", TemplateEvaluator.resolve("bean.field", env));
        assertEquals("a value", TemplateEvaluator.resolve("map.key", env));
        assertEquals(7, TemplateEvaluator.resolve("plain", env));
        assertEquals("stored whole", TemplateEvaluator.resolve("dotted.name", env));
        assertNull(TemplateEvaluator.resolve("item.missing", env));
        assertNull(TemplateEvaluator.resolve("missing.name", env));
    }

    private static List<Element> elements(Node node, String name) {
        List<Element> found = new ArrayList<>();
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child instanceof Element element) {
                if (element.getNodeName().equalsIgnoreCase(name)) {
                    found.add(element);
                }
                found.addAll(elements(element, name));
            }
        }
        return found;
    }

    @Test
    public void testLoopsConditionsAndLiteralValues() throws Exception {
        String xml = "<UI><Container>"
                + "<FOR list=\"items\" var=\"item\" index=\"i\">"
                + "<Label tag=\"item_{{ i }}\" text=\"{{ item.name }}\"/>"
                + "<IF var=\"item.hidden\"><Label tag=\"hidden_{{ i }}\"/></IF>"
                + "</FOR></Container></UI>";
        Map<String, Object> env = new HashMap<>();
        env.put("items", List.of(new Item("Cash $1 \\ back", false), new Item("Second", true)));

        Document document = XmlUtils.fromString(xml);
        Node root = TemplateEvaluator.getDefault(null).applyTemplateToDocument(document, null,
                document.getDocumentElement(), env);
        List<Element> labels = elements(root, "label");
        assertEquals(3, labels.size());
        assertEquals("item_0", labels.get(0).getAttribute("tag"));
        assertEquals("Cash $1 \\ back", labels.get(0).getAttribute("text"), "dollar signs and backslashes stay");
        assertEquals("Second", labels.get(1).getAttribute("text"));
        assertEquals("hidden_1", labels.get(2).getAttribute("tag"), "IF reads a dotted path");
    }
}
