package dev.sdui;

import tools.jackson.databind.JsonNode;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns one of our screens into a DivKit card. The data API is applied here, on the server:
 * repeats are expanded and {{bindings}} filled, so the app only has to draw what it receives.
 * Actions other than opening a web page use the sdui:// scheme, for the app to handle.
 */
public class DivKitExporter {
    private static final int MAX_REPEAT = 20;
    private static final int MAX_DIVS = 1000;
    private static final Pattern BINDING = Pattern.compile("\\{\\{([A-Za-z0-9_.-]+)}}");

    private static final String INK = "#EDEDF0", MUTED = "#8B8B94", PRIMARY = "#A3E635", ON_PRIMARY = "#0F1A02",
            DANGER = "#F87171", SUCCESS = "#4ADE80", BACKGROUND = "#0F0F12", SURFACE = "#17171A", LINE = "#3F3F46";

    private record Scope(JsonNode data, JsonNode item) {}

    private final Map<String, List<UiNode>> children = new LinkedHashMap<>();
    private final Map<String, Map<String, Object>> variables = new LinkedHashMap<>();
    private int divs;

    public static Map<String, Object> export(UiDocument document, JsonNode data, String logId) {
        return new DivKitExporter().run(document, data, logId);
    }

    private Map<String, Object> run(UiDocument document, JsonNode data, String logId) {
        document.nodes().forEach(n -> children.computeIfAbsent(n.parent(), k -> new ArrayList<>()).add(n));
        Map<String, Object> root = draw(document.nodes().get(0), new Scope(data, null), false);
        root.putIfAbsent("background", solid(BACKGROUND));

        Map<String, Object> card = new LinkedHashMap<>();
        card.put("log_id", logId);
        card.put("states", List.of(Map.of("state_id", 0, "div", root)));
        if (!variables.isEmpty()) card.put("variables", List.copyOf(variables.values()));
        return map("templates", Map.of(), "card", card);
    }

    private Map<String, Object> draw(UiNode node, Scope scope, boolean inRow) {
        divs++;
        Map<String, Object> p = node.props();
        Map<String, Object> div = switch (node.type()) {
            case "column", "row", "card" -> container(node, scope);
            case "text" -> text(p, scope);
            case "image" -> image(p, scope);
            case "button" -> button(node.id(), p, scope);
            case "textInput" -> input(p, scope);
            case "checkbox" -> checkbox(p, scope);
            default -> throw new GenerationException("Cannot export " + node.type());
        };
        // DivKit stretches everything by default, which would let the first child take a whole row.
        if (inRow) {
            boolean shares = switch (node.type()) {
                case "column", "card", "textInput" -> true;
                default -> false;
            };
            if (shares) div.put("width", map("type", "match_parent", "weight", 1));
            else div.putIfAbsent("width", map("type", "wrap_content"));
        }
        return div;
    }

    private Map<String, Object> container(UiNode node, Scope scope) {
        Map<String, Object> p = node.props();
        boolean row = node.type().equals("row");
        Map<String, Object> div = map("type", "container", "orientation", row ? "horizontal" : "vertical");

        List<Object> items = new ArrayList<>();
        List<UiNode> kids = children.getOrDefault(node.id(), List.of());
        for (Scope each : scopes(string(p, "repeat"), scope)) {
            for (UiNode kid : kids) {
                if (divs < MAX_DIVS) items.add(draw(kid, each, row));
            }
        }
        div.put("items", items);

        int gap = space(string(p, "gap"));
        if (gap > 0) div.put("item_spacing", gap);
        int padding = space(string(p, "padding"));
        if (padding > 0) div.put("paddings", map("left", padding, "right", padding, "top", padding, "bottom", padding));

        String align = string(p, "align");
        if (row) {
            div.put("content_alignment_vertical", switch (align) {
                case "start", "stretch" -> "top";
                case "end" -> "bottom";
                default -> "center";
            });
            div.put("content_alignment_horizontal", switch (string(p, "justify")) {
                case "center" -> "center";
                case "end" -> "end";
                case "between" -> "space-between";
                default -> "start";
            });
        } else if (align.equals("center") || align.equals("end")) {
            div.put("content_alignment_horizontal", align);
        }

        if (node.type().equals("card")) {
            div.put("background", solid(switch (string(p, "background")) {
                case "muted" -> "#121215";
                case "primary" -> "#1F2A12";
                case "danger" -> "#2A1618";
                case "success" -> "#13261A";
                default -> SURFACE;
            }));
            div.put("border", map("corner_radius", 12, "stroke", map("color", LINE, "width", 1)));
        }
        return div;
    }

    /** Without repeat, the children are drawn once; with it, once for each item of the list. */
    private List<Scope> scopes(String repeat, Scope scope) {
        if (repeat.isEmpty()) return List.of(scope);
        JsonNode list = lookup(repeat, scope);
        if (list == null || !list.isArray()) return List.of();
        List<Scope> each = new ArrayList<>();
        for (int i = 0; i < Math.min(list.size(), MAX_REPEAT); i++) each.add(new Scope(scope.data(), list.get(i)));
        return each;
    }

    private Map<String, Object> text(Map<String, Object> p, Scope scope) {
        String variant = string(p, "variant");
        Map<String, Object> div = map("type", "text", "text", literal(fill(string(p, "value"), scope)));
        div.put("font_size", switch (variant) {
            case "title" -> 28;
            case "heading" -> 17;
            case "caption" -> 12;
            default -> 14;
        });
        String weight = string(p, "weight");
        if (weight.equals("bold") || weight.equals("medium")) div.put("font_weight", weight);
        else if (variant.equals("title") || variant.equals("heading")) div.put("font_weight", "bold");
        div.put("text_color", switch (string(p, "color")) {
            case "muted" -> MUTED;
            case "primary" -> PRIMARY;
            case "danger" -> DANGER;
            case "success" -> SUCCESS;
            case "inverse" -> BACKGROUND;
            default -> INK;
        });
        if (string(p, "color").equals("inverse")) div.put("background", solid(INK));
        String align = string(p, "align");
        if (align.equals("center") || align.equals("end")) div.put("text_alignment_horizontal", align);
        return div;
    }

    private Map<String, Object> image(Map<String, Object> p, Scope scope) {
        String url = fill(string(p, "url"), scope);
        String alt = fill(string(p, "alt"), scope);
        String size = string(p, "size");
        Map<String, Object> width = switch (size) {
            case "sm" -> fixed(48);
            case "md" -> fixed(120);
            case "lg" -> fixed(220);
            default -> map("type", "match_parent");
        };
        int height = switch (size) {
            case "sm" -> 48;
            case "md" -> 120;
            case "lg" -> 160;
            default -> 180;
        };
        Map<String, Object> div;
        if (url.startsWith("https://")) {
            div = map("type", "image", "image_url", url, "scale", "fill");
        } else {
            // No picture to load, so show the description in a box of the same size.
            div = map("type", "text", "text", literal(alt.isEmpty() ? "image" : alt), "font_size", 11,
                    "text_color", MUTED, "text_alignment_horizontal", "center",
                    "text_alignment_vertical", "center", "background", solid(SURFACE));
        }
        div.put("width", width);
        div.put("height", fixed(height));
        div.put("border", map("corner_radius", 10));
        return div;
    }

    private Map<String, Object> button(String id, Map<String, Object> p, Scope scope) {
        String variant = string(p, "variant");
        Map<String, Object> div = map("type", "text", "text", literal(fill(string(p, "label"), scope)),
                "font_size", 14, "font_weight", "bold", "text_alignment_horizontal", "center",
                "paddings", map("left", 18, "right", 18, "top", 12, "bottom", 12));
        div.put("text_color", switch (variant) {
            case "secondary" -> PRIMARY;
            case "outline" -> INK;
            case "danger" -> "#210606";
            default -> ON_PRIMARY;
        });
        Map<String, Object> border = map("corner_radius", 10);
        switch (variant) {
            case "secondary" -> div.put("background", solid("#1F2A12"));
            case "outline" -> border.put("stroke", map("color", LINE, "width", 1));
            case "danger" -> div.put("background", solid(DANGER));
            default -> div.put("background", solid(PRIMARY));
        }
        div.put("border", border);

        if (p.get("action") instanceof Map<?, ?> action) {
            String type = String.valueOf(action.get("type"));
            String value = fill(String.valueOf(action.get("value")), scope);
            String url = null;
            if (type.equals("openUrl")) {
                if (value.startsWith("https://")) url = value;
            } else if (!type.equals("none")) {
                url = "sdui://" + type + "?value="
                        + URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
            }
            if (url != null) div.put("action", map("log_id", id, "url", literal(url)));
        }
        return div;
    }

    private Map<String, Object> input(Map<String, Object> p, Scope scope) {
        Map<String, Object> field = map("type", "input",
                "text_variable", variable(string(p, "name"), "string", ""),
                "hint_text", literal(fill(string(p, "placeholder"), scope)),
                "keyboard_type", switch (string(p, "inputType")) {
                    case "email" -> "email";
                    case "number" -> "number";
                    case "password" -> "password";
                    default -> "single_line_text";
                },
                "font_size", 14, "text_color", INK, "hint_color", MUTED,
                "paddings", map("left", 12, "right", 12, "top", 11, "bottom", 11),
                "border", map("corner_radius", 10, "stroke", map("color", LINE, "width", 1)));
        String label = fill(string(p, "label"), scope);
        if (label.isEmpty()) return field;
        return map("type", "container", "orientation", "vertical", "item_spacing", 6, "items",
                List.of(map("type", "text", "text", literal(label), "font_size", 13, "text_color", INK), field));
    }

    /** DivKit has no checkbox, so a switch stands in for it. */
    private Map<String, Object> checkbox(Map<String, Object> p, Scope scope) {
        Map<String, Object> toggle = map("type", "switch",
                "is_on_variable", variable(string(p, "name"), "boolean", false),
                "on_color", PRIMARY, "width", map("type", "wrap_content"));
        Map<String, Object> label = map("type", "text", "text", literal(fill(string(p, "label"), scope)),
                "font_size", 14, "text_color", INK);
        return map("type", "container", "orientation", "horizontal", "item_spacing", 10,
                "content_alignment_vertical", "center", "items", List.of(toggle, label));
    }

    /** Declares a card variable; a field repeated for a list gets a numbered name each time. */
    private String variable(String wanted, String type, Object initial) {
        String base = wanted.replaceAll("[^A-Za-z0-9_]", "_");
        if (!base.matches("[A-Za-z_].*")) base = "field_" + base;
        String name = base;
        for (int i = 2; variables.containsKey(name); i++) name = base + "_" + i;
        variables.put(name, map("name", name, "type", type, "value", initial));
        return name;
    }

    private static JsonNode lookup(String path, Scope scope) {
        String[] keys = path.split("\\.");
        JsonNode value = keys[0].equals("data") ? scope.data() : keys[0].equals("item") ? scope.item() : null;
        for (int i = 1; i < keys.length && value != null; i++) {
            if (value.isArray()) value = keys[i].matches("\\d{1,6}") ? value.get(Integer.parseInt(keys[i])) : null;
            else value = value.get(keys[i]);
        }
        return value;
    }

    private static String fill(String template, Scope scope) {
        return BINDING.matcher(template).replaceAll(match -> {
            JsonNode value = lookup(match.group(1), scope);
            return value == null || value.isNull() || value.isObject() || value.isArray()
                    ? "" : Matcher.quoteReplacement(value.asString());
        });
    }

    /** DivKit evaluates @{...}, so text from a screen or an API must not be able to contain one. */
    private static String literal(String value) {
        return value.contains("@{") ? value.replace("\\", "\\\\").replace("@{", "\\@{") : value;
    }

    private static String string(Map<String, Object> props, String name) {
        return props.get(name) instanceof String s ? s : "";
    }

    private static int space(String token) {
        return switch (token) {
            case "sm" -> 8;
            case "md" -> 12;
            case "lg" -> 20;
            default -> 0;
        };
    }

    private static Map<String, Object> fixed(int value) {
        return map("type", "fixed", "value", value);
    }

    private static List<Object> solid(String color) {
        return List.of(map("type", "solid", "color", color));
    }

    private static Map<String, Object> map(Object... keyThenValue) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyThenValue.length; i += 2) map.put((String) keyThenValue[i], keyThenValue[i + 1]);
        return map;
    }
}
