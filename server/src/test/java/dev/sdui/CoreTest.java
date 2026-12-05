package dev.sdui;

import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CoreTest {
    private final JsonMapper mapper = JsonMapper.builder().build();

    private static UiNode node(String id, String parent, String type, Map<String, Object> props) {
        return new UiNode(id, parent, type, props);
    }

    @Test
    void parserEmitsEachNodeHoweverTheTextIsSplit() {
        String json = "{\"nodes\":[{\"id\":\"a\",\"props\":{\"v\":\"} ] \\\" {\"}},{\"id\":\"b\",\"props\":{}}],\"unsupported\":[]}";
        List<String> nodes = new ArrayList<>();
        NodeStreamParser parser = new NodeStreamParser(nodes::add);
        json.chars().forEach(c -> parser.feed(String.valueOf((char) c)));

        assertEquals(2, nodes.size());
        assertEquals("a", mapper.readTree(nodes.get(0)).path("id").asString());
        assertEquals("} ] \" {", mapper.readTree(nodes.get(0)).path("props").path("v").asString());
        assertEquals(json, parser.fullText());
    }

    @Test
    void validatorFillsDefaults() {
        NodeValidator validator = new NodeValidator();
        UiNode root = validator.accept(node("root", "", "column", Map.of()));
        assertEquals("md", root.props().get("gap"));
        assertTrue(validator.errors().isEmpty());
    }

    @Test
    void validatorRejectsBadNodes() {
        NodeValidator validator = new NodeValidator();
        validator.accept(node("root", "", "column", Map.of()));
        assertNull(validator.accept(node("root", "root", "text", Map.of())));
        assertNull(validator.accept(node("a", "missing", "text", Map.of())));
        assertNull(validator.accept(node("b", "root", "script", Map.of())));
        assertNull(validator.accept(node("c", "root", "text", Map.of("onClick", "x"))));
        assertNull(validator.accept(node("d", "root", "image", Map.of("url", "javascript:alert(1)"))));
        assertNull(validator.accept(node("e", "root", "button",
                Map.of("action", Map.of("type", "openUrl", "value", "file:///etc/passwd")))));
        assertEquals(1, validator.document().nodes().size());
        assertFalse(validator.errors().isEmpty());
    }

    @Test
    void divKitConvertsSupportedElementsAndReportsTheRest() {
        var json = mapper.readTree("""
                {"card": {"log_id": "t", "states": [{"state_id": 0, "div": {"type": "container", "items": [
                  {"type": "text", "text": "Hello", "font_size": 28},
                  {"type": "text", "text": "Open", "action": {"log_id": "a", "url": "https://example.com"}},
                  {"type": "input", "text_variable": "email", "keyboard_type": "email"},
                  {"type": "slider"}
                ]}}]}}
                """);
        var result = DivKitConverter.convert(json);

        assertEquals(List.of("column", "column", "text", "button", "textInput"),
                result.document().nodes().stream().map(UiNode::type).toList());
        assertTrue(result.unsupported().contains("unsupported element: slider"));
    }

    @Test
    void invalidOutputGetsOneRepairAttempt() {
        List<List<String>> repairs = new ArrayList<>();
        UiGenerator flaky = new UiGenerator() {
            public List<String> generate(GenerationRequest r, List<String> errors, java.util.function.Consumer<String> out) {
                repairs.add(errors);
                out.accept("{\"id\":\"root\",\"parent\":\"\",\"type\":\"" + (errors.isEmpty() ? "bogus" : "column") + "\",\"props\":{}}");
                return List.of();
            }

            public tools.jackson.databind.JsonNode consult(AgentRole role, String input, GenerationRequest r) {
                throw new UnsupportedOperationException();
            }

            public String name() {
                return "flaky";
            }
        };
        int[] resets = {0};
        var result = new GenerationService(flaky, mapper).generate(new GenerationRequest("x", null, null, null),
                new GenerationService.Listener() {
                    public void node(UiNode n) {}

                    public void reset() {
                        resets[0]++;
                    }
                });

        assertEquals(1, result.document().nodes().size());
        assertEquals(2, repairs.size());
        assertFalse(repairs.get(1).isEmpty());
        assertEquals(1, resets[0]);
    }

    @Test
    void claudeRequestCanBeBuiltWithAnImage() {
        var client = AnthropicOkHttpClient.builder().apiKey("test-only-not-a-real-key").build();
        var params = new ClaudeGenerator(client, "claude-opus-5-5", mapper)
                .params(new GenerationRequest("copy this", null, "aGVsbG8=", "image/png"), List.of());
        assertEquals(1, params.messages().size());
        assertTrue(params.outputConfig().isPresent());
    }
}
