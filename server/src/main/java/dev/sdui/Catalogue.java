package dev.sdui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Single source of truth for components. The validator, the JSON schema sent to Claude and the
 * system prompt are all derived from it.
 */
public final class Catalogue {
    private Catalogue() {}

    public enum Kind { STRING, ENUM, ACTION }

    /** For ENUM props the first value is the default. */
    public record Prop(Kind kind, List<String> values) {}

    public static final List<String> ACTION_TYPES =
            List.of("none", "navigate", "submit", "openUrl", "showMessage");
    public static final Set<String> CONTAINERS = Set.of("column", "row", "card");
    public static final Map<String, Map<String, Prop>> COMPONENTS = new LinkedHashMap<>();

    private static final Prop TEXT = new Prop(Kind.STRING, List.of());
    private static final Prop ACTION = new Prop(Kind.ACTION, List.of());

    private static Prop oneOf(String... values) {
        return new Prop(Kind.ENUM, List.of(values));
    }

    private static void component(String type, Object... nameThenProp) {
        Map<String, Prop> props = new LinkedHashMap<>();
        for (int i = 0; i < nameThenProp.length; i += 2) {
            props.put((String) nameThenProp[i], (Prop) nameThenProp[i + 1]);
        }
        COMPONENTS.put(type, props);
    }

    static {
        Prop gap = oneOf("md", "none", "sm", "lg");
        Prop padding = oneOf("none", "sm", "md", "lg");
        component("column", "gap", gap, "align", oneOf("stretch", "start", "center", "end"), "padding", padding,
                "repeat", TEXT);
        component("row", "gap", gap, "align", oneOf("center", "start", "end", "stretch"),
                "justify", oneOf("start", "center", "end", "between"), "repeat", TEXT);
        component("card", "gap", gap, "padding", oneOf("md", "none", "sm", "lg"),
                "background", oneOf("surface", "muted", "primary", "danger", "success"), "repeat", TEXT);
        component("text", "value", TEXT, "variant", oneOf("body", "title", "heading", "caption"),
                "color", oneOf("default", "muted", "primary", "danger", "success", "inverse"),
                "weight", oneOf("regular", "medium", "bold"), "align", oneOf("start", "center", "end"));
        component("image", "url", TEXT, "alt", TEXT, "size", oneOf("md", "sm", "lg", "full"));
        component("button", "label", TEXT, "variant", oneOf("primary", "secondary", "outline", "danger"),
                "action", ACTION);
        component("textInput", "name", TEXT, "label", TEXT, "placeholder", TEXT,
                "inputType", oneOf("text", "email", "password", "number"));
        component("checkbox", "name", TEXT, "label", TEXT);
    }

    /**
     * Structured-output schema. It is not recursive (the API does not support that), and every
     * property is required so the schema has no optional or nullable fields.
     */
    public static Map<String, Object> jsonSchema() {
        List<Object> variants = new ArrayList<>();
        COMPONENTS.forEach((type, props) -> {
            Map<String, Object> propSchemas = new LinkedHashMap<>();
            props.forEach((name, prop) -> propSchemas.put(name, switch (prop.kind()) {
                case STRING -> string();
                case ENUM -> enumeration(prop.values());
                case ACTION -> object(Map.of("type", enumeration(ACTION_TYPES), "value", string()));
            }));
            Map<String, Object> node = new LinkedHashMap<>();
            node.put("id", string());
            node.put("parent", string());
            node.put("type", enumeration(List.of(type)));
            node.put("props", object(propSchemas));
            variants.add(object(node));
        });
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("nodes", Map.of("type", "array", "items", Map.of("anyOf", variants)));
        root.put("unsupported", Map.of("type", "array", "items", string()));
        return object(root);
    }

    public static String describe() {
        StringBuilder out = new StringBuilder();
        COMPONENTS.forEach((type, props) -> {
            out.append("- ").append(type).append(CONTAINERS.contains(type) ? " (container)" : "").append(": ");
            out.append(String.join(", ", props.entrySet().stream()
                    .map(e -> e.getKey() + switch (e.getValue().kind()) {
                        case STRING -> " (string)";
                        case ENUM -> " (" + String.join("|", e.getValue().values()) + ")";
                        case ACTION -> " ({type: " + String.join("|", ACTION_TYPES) + ", value: string})";
                    }).toList()));
            out.append('\n');
        });
        return out.toString();
    }

    private static Map<String, Object> string() {
        return Map.of("type", "string");
    }

    private static Map<String, Object> enumeration(List<String> values) {
        return Map.of("type", "string", "enum", values);
    }

    private static Map<String, Object> object(Map<String, Object> properties) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", List.copyOf(properties.keySet()));
        schema.put("additionalProperties", false);
        return schema;
    }
}
