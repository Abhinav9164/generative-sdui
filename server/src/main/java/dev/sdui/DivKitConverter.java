package dev.sdui;

import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic converter for a subset of DivKit: container, text, image, gif and input, plus
 * text with an action (treated as a button). Everything it skips or approximates is reported.
 */
public class DivKitConverter {
    private static final int MAX_DEPTH = 30;

    public record Result(UiDocument document, List<String> unsupported) {}

    private final NodeValidator validator = new NodeValidator();
    private final Set<String> notes = new LinkedHashSet<>();
    private int counter;

    public static boolean looksLikeDivKit(JsonNode json) {
        return json.path("card").path("states").isArray();
    }

    public static Result convert(JsonNode json) {
        return new DivKitConverter().run(json);
    }

    private Result run(JsonNode json) {
        if (!looksLikeDivKit(json) || !json.path("card").path("states").path(0).path("div").isObject()) {
            throw new GenerationException("Not a DivKit document: expected card.states[0].div");
        }
        if (json.has("templates") && !json.path("templates").isEmpty()) notes.add("templates are not supported");
        if (json.path("card").path("states").size() > 1) notes.add("only the first state was imported");
        if (json.path("card").has("variables")) notes.add("variables are not supported");

        add("root", "", "column", Map.of("padding", "md"));
        walk(json.path("card").path("states").path(0).path("div"), "root", 0);
        if (!validator.errors().isEmpty()) {
            throw new GenerationException("Could not convert: " + validator.errors().get(0));
        }
        return new Result(validator.document(), List.copyOf(notes));
    }

    private void walk(JsonNode div, String parent, int depth) {
        if (depth > MAX_DEPTH || counter >= NodeValidator.MAX_NODES - 1) {
            notes.add("document too large; the rest was skipped");
            return;
        }
        String type = div.path("type").asString("");
        String id = type + "-" + (++counter);
        if (type.equals("text") || type.equals("input")) {
            if (div.has("text_color") || div.has("background")) notes.add("custom colours and backgrounds were dropped");
        }
        switch (type) {
            case "container" -> {
                String orientation = div.path("orientation").asString("vertical");
                if (orientation.equals("overlap")) notes.add("overlap containers were stacked vertically");
                if (div.has("background")) notes.add("custom colours and backgrounds were dropped");
                if (div.has("action") || div.has("actions")) notes.add("actions on containers were dropped");
                add(id, parent, orientation.equals("horizontal") ? "row" : "column", Map.of());
                div.path("items").forEach(item -> walk(item, id, depth + 1));
            }
            case "text" -> text(div, id, parent);
            case "image", "gif" -> {
                String url = div.path(type.equals("gif") ? "gif_url" : "image_url").asString("");
                if (!url.isEmpty() && !url.startsWith("https://")) {
                    notes.add("non-https image URLs were removed");
                    url = "";
                }
                add(id, parent, "image", Map.of("url", url, "alt", "image"));
            }
            case "input" -> {
                String keyboard = div.path("keyboard_type").asString("");
                String inputType = switch (keyboard) {
                    case "email", "number", "password" -> keyboard;
                    default -> "text";
                };
                add(id, parent, "textInput", Map.of(
                        "name", plain(div.path("text_variable").asString(id)),
                        "placeholder", plain(div.path("hint_text").asString("")),
                        "inputType", inputType));
            }
            default -> notes.add("unsupported element: " + (type.isEmpty() ? "(no type)" : type));
        }
    }

    private void text(JsonNode div, String id, String parent) {
        String value = plain(div.path("text").asString(""));
        JsonNode action = div.has("action") ? div.path("action") : div.path("actions").path(0);
        if (action.isObject()) {
            String url = action.path("url").asString("");
            boolean web = url.startsWith("https://");
            if (!web) notes.add("custom or non-https actions were dropped");
            add(id, parent, "button", Map.of("label", value,
                    "action", Map.of("type", web ? "openUrl" : "none", "value", web ? url : "")));
            return;
        }
        int size = div.path("font_size").asInt(14);
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("value", value);
        props.put("variant", size >= 24 ? "title" : size >= 18 ? "heading" : size <= 12 ? "caption" : "body");
        props.put("weight", switch (div.path("font_weight").asString("regular")) {
            case "bold" -> "bold";
            case "medium" -> "medium";
            default -> "regular";
        });
        props.put("align", switch (div.path("text_alignment_horizontal").asString("start")) {
            case "center" -> "center";
            case "end", "right" -> "end";
            default -> "start";
        });
        add(id, parent, "text", props);
    }

    private String plain(String value) {
        if (value.contains("@{")) notes.add("expressions were kept as literal text");
        if (value.length() > 2000) {
            notes.add("very long text was shortened");
            return value.substring(0, 2000);
        }
        return value;
    }

    private void add(String id, String parent, String type, Map<String, Object> props) {
        validator.accept(new UiNode(id, parent, type, new LinkedHashMap<>(props)));
    }
}
