package dev.sdui;

/**
 * prompt: what to build or change. base: the screen being edited, or null.
 * imageBase64 and imageType: an optional screenshot or mockup. apiUrl: JSON to bind to.
 * context: set by the server, never by clients.
 */
public record GenerationRequest(String prompt, UiDocument base, String imageBase64, String imageType,
                                String apiUrl, String context) {
    public GenerationRequest(String prompt, UiDocument base, String imageBase64, String imageType) {
        this(prompt, base, imageBase64, imageType, null, "");
    }

    public GenerationRequest withContext(String text) {
        return new GenerationRequest(prompt, base, imageBase64, imageType, apiUrl, text);
    }

    public boolean hasImage() {
        return imageBase64 != null && !imageBase64.isEmpty();
    }

    public String sourceType() {
        if (hasImage()) return "image";
        return base == null ? "prompt" : "edit";
    }
}
