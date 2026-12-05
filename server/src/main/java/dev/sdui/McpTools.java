package dev.sdui;

import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The tools an AI agent can call. They go through ScreenService, so an agent is held to the same
 * validation as every other caller. Publishing is deliberately left to a person.
 */
@Component
public class McpTools {
    private static final Logger log = LoggerFactory.getLogger(McpTools.class);

    private static final String FORMAT = """
            A screen is {"schemaVersion": 1, "nodes": [{"id", "parent", "type", "props"}]}.
            The first node is the root: a column with parent "". Every other parent is the id of a
            container listed earlier. Image urls are empty or https.

            Components:
            """;

    private final ScreenService screens;
    private final JsonMapper mapper;

    public McpTools(ScreenService screens, JsonMapper mapper) {
        this.screens = screens;
        this.mapper = mapper;
    }

    public List<SyncToolSpecification> specifications() {
        Map<String, Object> id = Map.of("type", "string", "description", "Screen id");
        Map<String, Object> document = Map.of("type", "object",
                "description", "Screen document. Call get_component_catalogue for the format.");

        return List.of(
                tool("get_component_catalogue", "The screen format and every available component",
                        Map.of(), List.of(), args -> FORMAT + Catalogue.describe()),
                tool("list_screens", "All screens with their ids and names",
                        Map.of(), List.of(), args -> json(screens.list())),
                tool("get_screen", "The latest saved version of a screen",
                        Map.of("screenId", id), List.of("screenId"), args -> {
                            var versions = screens.versions(text(args, "screenId"));
                            if (versions.isEmpty()) throw new NotFoundException("The screen has no versions yet");
                            return json(versions.get(0));
                        }),
                tool("create_screen", "Create an empty screen and return its id",
                        Map.of("name", Map.of("type", "string")), List.of("name"),
                        args -> json(screens.create(text(args, "name")))),
                tool("validate_screen", "Check a screen document without saving it",
                        Map.of("document", document), List.of("document"), args -> {
                            screens.validate(node(args, "document"));
                            return "Valid";
                        }),
                tool("save_screen", "Validate a screen document and save it as a new version",
                        Map.of("screenId", id, "document", document, "note",
                                Map.of("type", "string", "description", "What changed")),
                        List.of("screenId", "document"), args -> {
                            var version = screens.save(text(args, "screenId"), node(args, "document"),
                                    args.get("note") instanceof String note ? note : "Saved by agent", "agent");
                            return "Saved version " + version.number();
                        }));
    }

    private SyncToolSpecification tool(String name, String description, Map<String, Object> properties,
                                       List<String> required, Function<Map<String, Object>, String> action) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", required);

        var definition = McpSchema.Tool.builder(name, schema).description(description).build();
        return new SyncToolSpecification(definition, (exchange, request) -> {
            try {
                Map<String, Object> args = request.arguments() == null ? Map.of() : request.arguments();
                return result(action.apply(args), false);
            } catch (GenerationException | NotFoundException e) {
                // Returned to the agent so it can correct its own mistake.
                return result(e.getMessage(), true);
            } catch (RuntimeException e) {
                log.error("Tool {} failed", name, e);
                return result("The tool failed. See the server log.", true);
            }
        });
    }

    private static McpSchema.CallToolResult result(String text, boolean error) {
        return McpSchema.CallToolResult.builder().addTextContent(text).isError(error).build();
    }

    private String json(Object value) {
        return mapper.writeValueAsString(value);
    }

    private static String text(Map<String, Object> args, String key) {
        if (args.get(key) instanceof String value) return value;
        throw new GenerationException("'" + key + "' must be a string");
    }

    /** Accepts an object, or the same object sent as a JSON string. */
    private JsonNode node(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value == null) throw new GenerationException("'" + key + "' is required");
        try {
            return value instanceof String s ? mapper.readTree(s) : mapper.valueToTree(value);
        } catch (JacksonException e) {
            throw new GenerationException("'" + key + "' is not valid JSON");
        }
    }
}
