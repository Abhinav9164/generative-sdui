package dev.sdui;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetAddress;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class WorkflowTest {
    private final JsonMapper mapper = JsonMapper.builder().build();

    private Workflow workflow(UiGenerator generator) {
        // Validation is the only part of ScreenService these stages use, so no repository is needed.
        return new Workflow(generator, new DataFetcher(mapper), new ScreenService(null, mapper), mapper);
    }

    private static Workflow.Input input(int round, List<Workflow.Requirement> requirements, UiDocument document) {
        return new Workflow.Input("x", null, null, null, null, round, requirements, null, null, document, null, null);
    }

    @Test
    void questionsStopAfterTheRoundLimitWithoutCallingTheModel() {
        var result = workflow(null).clarify(input(Workflow.MAX_QUESTION_ROUNDS, null, null));
        assertTrue(result.questions().isEmpty());
    }

    @Test
    void aRequirementQaSkippedIsNotPassed() {
        UiGenerator forgetful = new UiGenerator() {
            public JsonNode consult(AgentRole role, String in, GenerationRequest r) {
                return mapper.valueToTree(Map.of("summary", "s", "checks",
                        List.of(Map.of("id", "R1", "passed", true, "how", "h", "finding", "f"))));
            }

            public List<String> generate(GenerationRequest r, List<String> errors, Consumer<String> out) {
                return List.of();
            }

            public String name() {
                return "forgetful";
            }
        };
        var screen = new UiDocument(1, List.of(new UiNode("root", "", "column", Map.of())));
        var report = workflow(forgetful).test(input(0,
                List.of(new Workflow.Requirement("R1", "a"), new Workflow.Requirement("R2", "b")), screen));

        assertTrue(report.checks().get(0).passed());
        assertFalse(report.checks().get(1).passed());
        assertFalse(report.approved());
    }

    @Test
    void codeChecksFindDeadButtonsAndBrokenBindings() {
        var screen = new UiDocument(1, List.of(
                new UiNode("root", "", "column", Map.of()),
                new UiNode("list", "root", "column", Map.of("repeat", "data.people")),
                new UiNode("ok", "list", "text", Map.of("value", "{{item.name}}")),
                new UiNode("bad", "list", "text", Map.of("value", "{{item.age}}")),
                new UiNode("go", "root", "button",
                        Map.of("label", "Go", "action", Map.of("type", "none", "value", "")))));
        var results = workflow(null).automaticChecks(screen, mapper.readTree("{\"people\":[{\"name\":\"Ada\"}]}"));

        assertEquals("go", results.get(1).detail());
        assertTrue(results.get(2).passed());
        assertEquals("bad → item.age", results.get(3).detail());
    }

    @Test
    void buildingNeedsAnApprovedDesign() {
        var requirements = List.of(new Workflow.Requirement("R1", "a"));
        assertThrows(GenerationException.class, () -> workflow(null).buildContext(input(0, requirements, null)));
    }

    @Test
    void onlyPublicHttpsApisCanBeFetched() throws Exception {
        for (String url : List.of("http://example.com", "https://127.0.0.1/x", "https://localhost/x",
                "https://10.0.0.5/x", "https://169.254.169.254/latest", "https://[::1]/x", "file:///etc/passwd",
                "https://user@example.com/x")) {
            assertThrows(GenerationException.class, () -> DataFetcher.checked(url), url);
        }
        assertFalse(DataFetcher.isPublic(InetAddress.getByName("100.64.0.1")));
        assertTrue(DataFetcher.isPublic(InetAddress.getByName("93.184.215.14")));
    }

    @Test
    void apiShapeIsDescribedForTheAgents() {
        String fields = DataFetcher.describe(mapper.readTree("{\"results\":[{\"name\":\"Ada\"}],\"total\":1}"));
        assertTrue(fields.contains("data.results : list"));
        assertTrue(fields.contains("item.name = Ada"));
        assertTrue(fields.contains("data.total = 1"));
    }

    @Test
    void imagesMayBindToDataButNotToOtherSchemes() {
        NodeValidator validator = new NodeValidator();
        validator.accept(new UiNode("root", "", "column", Map.of()));
        assertNotNull(validator.accept(new UiNode("a", "root", "image", Map.of("url", "{{item.photo}}"))));
        assertNull(validator.accept(new UiNode("b", "root", "image", Map.of("url", "javascript:{{x}}"))));
    }
}
