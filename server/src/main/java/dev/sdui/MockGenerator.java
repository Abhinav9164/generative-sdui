package dev.sdui;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Canned screens so the app and tests run without an API key. It does not understand prompts. */
public class MockGenerator implements UiGenerator {
    private final JsonMapper mapper;
    private final long delayMs;

    public MockGenerator(JsonMapper mapper, long delayMs) {
        this.mapper = mapper;
        this.delayMs = delayMs;
    }

    @Override
    public String name() {
        return "mock";
    }

    @Override
    public JsonNode consult(AgentRole role, String input, GenerationRequest request) {
        pause();
        return mapper.valueToTree(switch (role) {
            case CLARIFY -> Map.of("summary", "Mock: you want " + request.prompt(),
                    "questions", input.contains("Answers from the user:") ? List.of() : List.of(
                            Map.of("question", "Who is this screen for?",
                                    "options", List.of("New users", "Returning users")),
                            Map.of("question", "What is the one main action?",
                                    "options", List.of("Pay", "Sign in", "Save"))));
            case PRD -> Map.of("summary", "Mock requirements for: " + request.prompt(), "title", "Mock screen",
                    "requirements", List.of("A clear title is shown", "The user can enter their details",
                            "There is one primary action"),
                    "outOfScope", List.of("Real payments"));
            case DESIGNER -> Map.of("summary", "Single column: header, form, action",
                    "sections", List.of(
                            section("Header", "Say where the user is", "stack", "text", "Checkout"),
                            section("Details", "Collect input", "card", "textInput", "Coupon code"),
                            section("Action", "Finish the task", "stack", "button", "Pay now")));
            case QA -> Map.of("summary", "Mock review: nothing was really checked", "checks",
                    Pattern.compile("(?m)^(R\\d+)\\. ").matcher(input).results()
                            .map(m -> Map.of("id", m.group(1), "passed", true,
                                    "how", "Mock mode", "finding", "Assumed to pass"))
                            .toList());
        });
    }

    private static Map<String, Object> section(String title, String purpose, String layout, String type,
                                               String label) {
        return Map.of("title", title, "purpose", purpose, "layout", layout,
                "elements", List.of(Map.of("type", type, "label", label)));
    }

    @Override
    public List<String> generate(GenerationRequest request, List<String> repairErrors, Consumer<String> onNode) {
        List<UiNode> nodes = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        notes.add("Mock mode: this is a canned screen. Set ANTHROPIC_API_KEY to use Claude.");
        if (request.base() != null) {
            nodes.addAll(request.base().nodes());
            nodes.add(text("edit-" + nodes.size(), nodes.get(0).id(), "Edit requested: " + request.prompt(), "caption"));
        } else if (request.prompt().toLowerCase().contains("login")) {
            nodes.add(node("root", "", "column", Map.of("padding", "lg")));
            nodes.add(text("title", "root", "Welcome back", "title"));
            nodes.add(node("email", "root", "textInput", Map.of("name", "email", "label", "Email", "inputType", "email")));
            nodes.add(node("password", "root", "textInput",
                    Map.of("name", "password", "label", "Password", "inputType", "password")));
            nodes.add(node("submit", "root", "button",
                    Map.of("label", "Sign in", "action", Map.of("type", "submit", "value", "login"))));
        } else {
            nodes.add(node("root", "", "column", Map.of("padding", "lg")));
            nodes.add(text("title", "root", "Checkout", "title"));
            nodes.add(node("summary", "root", "card", Map.of("background", "muted")));
            nodes.add(text("item", "summary", "1 x Wireless headphones", "body"));
            nodes.add(text("total", "summary", "Total: $59.00", "heading"));
            nodes.add(node("coupon", "root", "textInput", Map.of("name", "coupon", "label", "Coupon code")));
            nodes.add(node("terms", "root", "checkbox", Map.of("name", "terms", "label", "I accept the terms")));
            nodes.add(node("pay", "root", "button",
                    Map.of("label", "Pay now", "action", Map.of("type", "submit", "value", "order"))));
        }
        for (UiNode n : nodes) {
            pause();
            onNode.accept(mapper.writeValueAsString(n));
        }
        return notes;
    }

    private void pause() {
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GenerationException("Generation was interrupted.");
        }
    }

    private static UiNode node(String id, String parent, String type, Map<String, Object> props) {
        return new UiNode(id, parent, type, props);
    }

    private static UiNode text(String id, String parent, String value, String variant) {
        return node(id, parent, "text", Map.of("value", value, "variant", variant));
    }
}
