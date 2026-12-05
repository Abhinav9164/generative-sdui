package dev.sdui;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/** dataUrl is the API whose JSON fills the screen's {{bindings}}, or null. */
public record UiDocument(int schemaVersion, List<UiNode> nodes,
                         @JsonInclude(JsonInclude.Include.NON_NULL) String dataUrl) {
    public static final int CURRENT_VERSION = 1;

    public UiDocument(int schemaVersion, List<UiNode> nodes) {
        this(schemaVersion, nodes, null);
    }

    public UiDocument withDataUrl(String url) {
        return new UiDocument(schemaVersion, nodes, url == null || url.isBlank() ? null : url);
    }
}
