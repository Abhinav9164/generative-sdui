package dev.sdui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Validates nodes one at a time, so a streamed screen can be checked as it arrives. Parents must
 * come before children. Missing enum props get their default. Use one instance per document.
 */
public class NodeValidator {
    public static final int MAX_NODES = 200;
    private static final int MAX_STRING = 2000;

    /** A whole-value data binding such as {{item.photo}}; the client checks the resolved value. */
    private static final String BINDING = "\\{\\{[A-Za-z0-9_.-]+}}";

    private final Map<String, String> typesById = new LinkedHashMap<>();
    private final List<UiNode> accepted = new ArrayList<>();
    private final List<String> errors = new ArrayList<>();

    /** Returns the normalised node, or null if it was rejected. */
    public UiNode accept(UiNode node) {
        int before = errors.size();
        String id = node.id();
        String label = "node '" + id + "'";
        if (id == null || id.isBlank()) errors.add("a node has no id");
        else if (typesById.containsKey(id)) errors.add(label + ": duplicate id");
        if (accepted.size() >= MAX_NODES) errors.add("more than " + MAX_NODES + " nodes");

        String parent = node.parent() == null ? "" : node.parent();
        if (parent.isEmpty()) {
            if (!accepted.isEmpty()) errors.add(label + ": only the first node may be the root");
        } else if (!typesById.containsKey(parent)) {
            errors.add(label + ": parent '" + parent + "' does not appear before it");
        } else if (!Catalogue.CONTAINERS.contains(typesById.get(parent))) {
            errors.add(label + ": parent '" + parent + "' is not a container");
        }

        Map<String, Catalogue.Prop> spec = node.type() == null ? null : Catalogue.COMPONENTS.get(node.type());
        if (spec == null) {
            errors.add(label + ": unknown type '" + node.type() + "'");
            return null;
        }
        Map<String, Object> given = node.props() == null ? Map.of() : node.props();
        given.keySet().stream().filter(k -> !spec.containsKey(k))
                .forEach(k -> errors.add(label + ": unknown prop '" + k + "'"));

        Map<String, Object> props = new LinkedHashMap<>();
        spec.forEach((name, prop) -> {
            Object value = given.get(name);
            switch (prop.kind()) {
                case STRING -> {
                    if (value == null) props.put(name, "");
                    else if (value instanceof String s && s.length() <= MAX_STRING) props.put(name, s);
                    else errors.add(label + ": '" + name + "' must be a string up to " + MAX_STRING + " characters");
                }
                case ENUM -> {
                    if (value == null) props.put(name, prop.values().get(0));
                    else if (value instanceof String s && prop.values().contains(s)) props.put(name, value);
                    else errors.add(label + ": '" + name + "' must be one of " + prop.values());
                }
                case ACTION -> props.put(name, action(value, label));
            }
        });
        if (node.type().equals("image") && !isSafeUrl(props.get("url"))) {
            errors.add(label + ": image url must be empty or https");
        }
        if (errors.size() > before) return null;

        UiNode clean = new UiNode(id, parent, node.type(), props);
        typesById.put(id, node.type());
        accepted.add(clean);
        return clean;
    }

    private Map<String, Object> action(Object value, String label) {
        Map<String, Object> none = Map.of("type", "none", "value", "");
        if (value == null) return none;
        if (!(value instanceof Map<?, ?> map) || !(map.get("type") instanceof String type)
                || !Catalogue.ACTION_TYPES.contains(type)) {
            errors.add(label + ": invalid action");
            return none;
        }
        String target = map.get("value") instanceof String s ? s : "";
        if (type.equals("openUrl") && !target.startsWith("https://") && !target.matches(BINDING)) {
            errors.add(label + ": openUrl needs an https url");
        }
        Map<String, Object> clean = new LinkedHashMap<>();
        clean.put("type", type);
        clean.put("value", target);
        return clean;
    }

    private static boolean isSafeUrl(Object url) {
        return url instanceof String s && (s.isEmpty() || s.startsWith("https://") || s.matches(BINDING));
    }

    public List<String> errors() {
        List<String> all = new ArrayList<>(errors);
        if (accepted.isEmpty()) all.add("the screen has no valid nodes");
        return all;
    }

    public UiDocument document() {
        return new UiDocument(UiDocument.CURRENT_VERSION, List.copyOf(accepted));
    }
}
