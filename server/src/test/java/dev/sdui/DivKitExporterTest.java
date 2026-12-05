package dev.sdui;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DivKitExporterTest {
    private final JsonMapper mapper = JsonMapper.builder().build();

    private static UiNode node(String id, String parent, String type, Map<String, Object> props) {
        return new UiNode(id, parent, type, props);
    }

    private JsonNode export(List<UiNode> nodes, String data) {
        return mapper.valueToTree(DivKitExporter.export(new UiDocument(1, nodes),
                data == null ? null : mapper.readTree(data), "test"));
    }

    @Test
    void expandsListsAndFillsBindingsFromTheData() {
        var out = export(List.of(
                node("root", "", "column", Map.of("repeat", "data.videos")),
                node("t", "root", "text", Map.of("value", "{{item.title}} · {{data.site}}")),
                node("b", "root", "button", Map.of("label", "Watch",
                        "action", Map.of("type", "showMessage", "value", "Playing {{item.title}}")))),
                "{\"site\":\"Tube\",\"videos\":[{\"title\":\"A $1\"},{\"title\":\"B\"}]}");

        JsonNode items = out.path("card").path("states").get(0).path("div").path("items");
        assertEquals(4, items.size());
        assertEquals("A $1 · Tube", items.get(0).path("text").asString());
        assertEquals("B · Tube", items.get(2).path("text").asString());
        assertEquals("sdui://showMessage?value=Playing%20B", items.get(3).path("action").path("url").asString());
    }

    @Test
    void declaresVariablesForFieldsAndUsesASwitchForACheckbox() {
        var out = export(List.of(
                node("root", "", "column", Map.of()),
                node("a", "root", "textInput", Map.of("name", "e-mail", "inputType", "email")),
                node("b", "root", "textInput", Map.of("name", "e-mail", "inputType", "password")),
                node("c", "root", "checkbox", Map.of("name", "agree", "label", "I agree"))), null);

        JsonNode items = out.path("card").path("states").get(0).path("div").path("items");
        assertEquals("e_mail", items.get(0).path("text_variable").asString());
        assertEquals("e_mail_2", items.get(1).path("text_variable").asString());
        assertEquals("password", items.get(1).path("keyboard_type").asString());
        assertEquals("switch", items.get(2).path("items").get(0).path("type").asString());
        assertEquals(3, out.path("card").path("variables").size());
    }

    @Test
    void apiTextCannotRunAsAnExpressionAndUnsafeLinksAreDropped() {
        var out = export(List.of(
                node("root", "", "column", Map.of()),
                node("t", "root", "text", Map.of("value", "{{data.name}}")),
                node("b", "root", "button", Map.of("label", "Go",
                        "action", Map.of("type", "openUrl", "value", "{{data.link}}")))),
                "{\"name\":\"@{secret}\",\"link\":\"javascript:alert(1)\"}");

        JsonNode items = out.path("card").path("states").get(0).path("div").path("items");
        assertEquals("\\@{secret}", items.get(0).path("text").asString());
        assertTrue(items.get(1).path("action").isMissingNode());
    }
}
