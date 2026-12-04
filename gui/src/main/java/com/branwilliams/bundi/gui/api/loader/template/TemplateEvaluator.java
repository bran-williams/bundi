package com.branwilliams.bundi.gui.api.loader.template;

import com.branwilliams.bundi.gui.api.loader.template.evaluators.VarSetNodeEvaluator;
import com.branwilliams.bundi.gui.api.loader.template.evaluators.ElseNodeEvaluator;
import com.branwilliams.bundi.gui.api.loader.template.evaluators.ForNodeEvaluator;
import com.branwilliams.bundi.gui.api.loader.template.evaluators.IfNodeEvaluator;
import com.branwilliams.bundi.gui.api.loader.template.evaluators.ImportNodeEvaluator;
import com.branwilliams.bundi.gui.util.XmlUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Node;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class TemplateEvaluator {

    /**
     * Group 1 matches: "{{ variable name }}" for environment variables given to this loader.
     * */
    private final Pattern environmentVariablePattern = Pattern.compile("\\{\\{\\s*([\\w\\d]+[^\\s]*)\\s*}}");

    private final Logger log = LoggerFactory.getLogger(getClass());

    private final Map<String, NodeEvaluator> evaluators = new HashMap<>();

    private Document currentlyLoadingDocument;

    public TemplateEvaluator() {
    }

    public static TemplateEvaluator getDefault(Path directory) {
        TemplateEvaluator templateEvaluator = new TemplateEvaluator();

        templateEvaluator.addNodeEvaluator(new VarSetNodeEvaluator());

        if (directory != null)
            templateEvaluator.addNodeEvaluator(new ImportNodeEvaluator(directory));

        templateEvaluator.addNodeEvaluator(new IfNodeEvaluator());
        templateEvaluator.addNodeEvaluator(new ElseNodeEvaluator());
        templateEvaluator.addNodeEvaluator(new ForNodeEvaluator());

        return templateEvaluator;
    }

    private void addNodeEvaluator(NodeEvaluator evaluator) {
        if (evaluators.containsKey(evaluator.getNodeName())) {
            log.error("Unable to override evaluator for node type \"" + evaluator.getNodeName() + "\"");
        } else {
            evaluators.put(evaluator.getNodeName(), evaluator);
        }
    }

    public Node applyTemplateToDocument(Document document, Node parent, Node original, Map<String, Object> env) {
        this.currentlyLoadingDocument = document;
        Node applied = applyTemplateToDocument(parent, original, env);
        this.currentlyLoadingDocument = null;
        return applied;
    }

    public Node applyTemplateToDocument(Node parent, Node original, Map<String, Object> env) {
        String nodeName = original.getNodeName().toLowerCase();
        if (evaluators.containsKey(nodeName)) {
            NodeEvaluator evaluator = evaluators.get(nodeName);
            evaluator.applyTemplateToDocument(parent, original, env, this);
        } else {
            Node copy = original.cloneNode(false);
            XmlUtils.forAttributes(copy, (attr) -> {
                try {
                    attr.setNodeValue(replaceEnvironmentVariables(attr.getNodeValue(), env));
                } catch (IllegalArgumentException e) {
                    log.error("Unable to set node attribute: " + attr.getNodeName(), e);
                }
            });

            if (parent == null) {
                parent = copy;
            } else {
                parent.appendChild(copy);
            }
            XmlUtils.forChildren(original, (c) -> applyTemplateToDocument(copy, c, env));
        }
        return parent;
    }

    private String replaceEnvironmentVariables(String input, Map<String, Object> env) {
        Matcher matcher = environmentVariablePattern.matcher(input);
        // Values are inserted literally: dollar signs and backslashes in them aren't group references.
        return matcher.replaceAll((result) -> Matcher.quoteReplacement(String.valueOf(resolve(result.group(1), env))));
    }

    /**
     * Looks up a variable, following dots into its value: {@code world.name} is the {@code name} of the
     * {@code world} variable. Each step reads a map's key, a record component, a getter ({@code getName()} or
     * {@code isName()}), a no-argument method, or a public field.
     *
     * @return The value, or null if any step is missing.
     * */
    public static Object resolve(String path, Map<String, Object> env) {
        String[] parts = path.split("\\.");
        Object value = env.get(parts[0]);
        if (value == null && !env.containsKey(parts[0])) {
            // A dotted name stored whole, e.g. env.put("world.name", ...).
            return env.get(path);
        }
        for (int i = 1; i < parts.length && value != null; i++) {
            value = property(value, parts[i]);
        }
        return value;
    }

    private static Object property(Object owner, String name) {
        if (owner instanceof Map<?, ?> map) {
            return map.get(name);
        }
        Class<?> type = owner.getClass();
        String capitalized = name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
        for (String methodName : new String[] {name, "get" + capitalized, "is" + capitalized}) {
            try {
                java.lang.reflect.Method method = type.getMethod(methodName);
                if (method.getReturnType() != void.class) {
                    return method.invoke(owner);
                }
            } catch (NoSuchMethodException ignored) {
                // Try the next form.
            } catch (ReflectiveOperationException | RuntimeException e) {
                return null;
            }
        }
        try {
            return type.getField(name).get(owner);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    public Document getCurrentlyLoadingDocument() {
        return currentlyLoadingDocument;
    }
}
