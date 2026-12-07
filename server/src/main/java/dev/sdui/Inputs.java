package dev.sdui;

import java.util.Base64;

/** Checks on what clients send, shared by every endpoint that can reach a model. */
final class Inputs {
    private static final int MAX_IMAGE_BYTES = 5 * 1024 * 1024;

    private Inputs() {}

    static Workflow.Input checked(Workflow.Input in) {
        String prompt = in.prompt() == null ? "" : in.prompt().strip();
        if (prompt.length() > 4000) throw bad("Prompt is too long");
        boolean hasImage = in.imageBase64() != null && !in.imageBase64().isEmpty();
        if (prompt.isEmpty() && !hasImage) throw bad("Give a prompt or an image");
        if (hasImage) image(in.imageBase64(), in.imageType());
        if (in.feedback() != null && in.feedback().length() > 2000) throw bad("Feedback is too long");
        if (in.answers() != null && (in.answers().size() > 10 || in.answers().stream().anyMatch(
                a -> a == null || tooLong(a.question(), 500) || tooLong(a.answer(), 1000)))) {
            throw bad("Answers are too long");
        }
        if (in.requirements() != null && (in.requirements().size() > 12 || in.requirements().stream().anyMatch(
                r -> r == null || tooLong(r.id(), 10) || tooLong(r.text(), 500)))) {
            throw bad("Use at most 12 requirements of up to 500 characters");
        }
        if (in.design() != null && in.design().toString().length() > 20_000) throw bad("The design is too large");
        if (in.screenGoal() != null && in.screenGoal().length() > 1000) throw bad("The screen description is too long");
        if (in.screens() != null && (in.screens().size() > 20 || in.screens().stream().anyMatch(
                s -> s == null || tooLong(s.slug(), 60) || tooLong(s.title(), 200)))) {
            throw bad("Use at most 20 other screens");
        }
        String apiUrl = in.apiUrl() == null || in.apiUrl().isBlank() ? null : in.apiUrl().strip();
        return new Workflow.Input(prompt, in.imageBase64(), in.imageType(), apiUrl, in.answers(), in.round(),
                in.requirements(), in.design(), in.feedback(), in.document(), in.screenGoal(), in.screens());
    }

    /** Checks the file's first bytes rather than trusting the declared type. */
    static void image(String base64, String type) {
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw bad("Image is not valid base64");
        }
        if (bytes.length > MAX_IMAGE_BYTES) throw bad("Image must be 5 MB or smaller");
        boolean png = "image/png".equals(type) && bytes.length > 4
                && bytes[0] == (byte) 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G';
        boolean jpeg = "image/jpeg".equals(type) && bytes.length > 3
                && bytes[0] == (byte) 0xFF && bytes[1] == (byte) 0xD8 && bytes[2] == (byte) 0xFF;
        if (!png && !jpeg) throw bad("Only PNG and JPEG images are supported");
    }

    private static boolean tooLong(String value, int max) {
        return value == null || value.length() > max;
    }

    private static GenerationException bad(String message) {
        return new GenerationException(message);
    }
}
