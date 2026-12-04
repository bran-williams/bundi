package com.branwilliams.cubes.gui;

import com.branwilliams.bundi.engine.util.IOUtils;
import com.branwilliams.bundi.gui.api.loader.template.TemplateEvaluator;
import com.branwilliams.bundi.gui.util.XmlUtils;
import com.branwilliams.cubes.save.WorldSave;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every screen's UI file expands with the environment its screen gives it, and has every tag the screen looks up.
 * (Building the components themselves needs an OpenGL context for fonts.)
 */
public class ScreenLayoutTest {

    /** Expands a UI resource as the loader would, and returns its elements' tags and attribute values. */
    private static Expanded expand(String resource, Map<String, Object> env) throws Exception {
        String xml = IOUtils.readResource(resource, null);
        assertNotNull(xml, "missing " + resource);
        Document document = XmlUtils.fromString(xml);
        Node root = TemplateEvaluator.getDefault(Path.of(".")).applyTemplateToDocument(document, null,
                document.getDocumentElement(), env);
        Expanded expanded = new Expanded(new HashSet<>(), new HashSet<>());
        collect(root, expanded);
        return expanded;
    }

    private record Expanded(Set<String> tags, Set<String> values) {}

    private static void collect(Node node, Expanded expanded) {
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element element) {
                if (element.hasAttribute("tag")) {
                    expanded.tags().add(element.getAttribute("tag"));
                }
                for (int a = 0; a < element.getAttributes().getLength(); a++) {
                    expanded.values().add(element.getAttributes().item(a).getNodeValue());
                }
                collect(element, expanded);
            }
        }
    }

    private static void assertNoUnresolvedVariables(Expanded expanded, String resource) {
        for (String value : expanded.values()) {
            assertFalse(value.contains("{{"), resource + " left a variable: " + value);
            assertNotEquals("null", value, resource + " has a variable its environment doesn't set");
        }
    }

    @Test
    public void testTitle() throws Exception {
        Expanded title = expand("cubes/ui/title.xml", Map.of());
        assertTrue(title.tags().containsAll(Set.of("play_button", "quit_button", "backdrop")), title.tags().toString());
        assertNoUnresolvedVariables(title, "title.xml");
    }

    @Test
    public void testWorldList() throws Exception {
        List<WorldListScreen.WorldEntry> entries = List.of(
                WorldListScreen.entry(new WorldSave.Summary(Path.of("a"), "Alpha", 1000L, 500L, 42L, false)),
                WorldListScreen.entry(new WorldSave.Summary(Path.of("b"), "b", 0L, 0L, 0L, true)),
                WorldListScreen.entry(new WorldSave.Summary(Path.of("c"), "Gamma $5", 2000L, 500L, -7L, false)));
        Map<String, Object> env = new HashMap<>();
        env.put("worlds", entries);
        env.put("empty", false);
        env.put("status", "");
        Expanded list = expand("cubes/ui/world-list.xml", env);
        assertTrue(list.tags().containsAll(Set.of("world_0", "world_1", "world_2", "play_button", "create_button",
                "edit_button", "delete_button", "cancel_button", "status_label")), list.tags().toString());
        assertFalse(list.tags().contains("world_3"));
        assertTrue(list.values().contains("Gamma $5"));
        assertTrue(list.values().stream().anyMatch(value -> value.contains("Seed 42")));
        assertTrue(list.values().stream().anyMatch(value -> value.contains("can only be deleted")),
                "a damaged world says so");
        assertNoUnresolvedVariables(list, "world-list.xml");

        env.put("worlds", List.of());
        env.put("empty", true);
        Expanded empty = expand("cubes/ui/world-list.xml", env);
        assertTrue(empty.values().stream().anyMatch(value -> value.startsWith("No worlds yet")));
    }

    @Test
    public void testDialogs() throws Exception {
        Map<String, Object> confirm = new HashMap<>();
        confirm.put("title", "Delete this world?");
        confirm.put("message", "m");
        confirm.put("detail", "d");
        confirm.put("confirmText", "Delete");
        confirm.put("confirmColor", ConfirmScreen.DANGER_COLOR);
        Expanded confirmUi = expand("cubes/ui/confirm.xml", confirm);
        assertTrue(confirmUi.tags().containsAll(Set.of("confirm_button", "cancel_button")));
        assertNoUnresolvedVariables(confirmUi, "confirm.xml");

        Expanded create = expand("cubes/ui/create-world.xml", Map.of("name", "", "seed", "", "status", ""));
        assertTrue(create.tags().containsAll(Set.of("name_field", "seed_field", "create_button", "cancel_button",
                "status_label")));
        assertNoUnresolvedVariables(create, "create-world.xml");

        Expanded edit = expand("cubes/ui/edit-world.xml", Map.of("name", "World", "status", "",
                "details", List.of("Seed: 1", "Created: x")));
        assertTrue(edit.tags().containsAll(Set.of("name_field", "save_button", "cancel_button", "status_label")));
        assertTrue(edit.values().contains("Seed: 1"));
        assertNoUnresolvedVariables(edit, "edit-world.xml");
    }

    @Test
    public void testInGameScreens() throws Exception {
        Expanded pause = expand("cubes/ui/pause.xml", Map.of("worldName", "World"));
        assertTrue(pause.tags().containsAll(Set.of("resume_button", "save_button", "save_label", "quit_button")));
        assertNoUnresolvedVariables(pause, "pause.xml");

        Expanded loading = expand("cubes/ui/loading.xml", Map.of("title", "Loading World"));
        assertTrue(loading.tags().contains("progress_label"));
        assertNoUnresolvedVariables(loading, "loading.xml");
    }
}
