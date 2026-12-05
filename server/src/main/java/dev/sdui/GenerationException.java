package dev.sdui;

/** A failure whose message is safe to show to the user. */
public class GenerationException extends RuntimeException {
    public GenerationException(String message) {
        super(message);
    }
}
