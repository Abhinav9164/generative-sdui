package dev.sdui;

import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.function.Consumer;

public interface UiGenerator {
    /**
     * Streams raw node JSON to onNode. repairErrors is empty on the first attempt.
     * Returns notes on anything that could not be represented.
     */
    List<String> generate(GenerationRequest request, List<String> repairErrors, Consumer<String> onNode);

    /** A non-streaming answer from the PM, designer or QA agent, shaped by the role's schema. */
    JsonNode consult(AgentRole role, String input, GenerationRequest request);

    String name();
}
