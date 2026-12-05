package dev.sdui;

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "sdui.mock=true", "spring.datasource.url=jdbc:h2:mem:mcp;DB_CLOSE_DELAY=-1"})
class McpTest {
    @LocalServerPort
    int port;

    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void anAgentCanSaveOnlyValidScreens() {
        var transport = HttpClientStreamableHttpTransport.builder("http://127.0.0.1:" + port)
                .endpoint("/mcp").build();
        try (var client = McpClient.sync(transport).build()) {
            client.initialize();
            assertEquals(6, client.listTools().tools().size());

            var created = call(client, "create_screen", Map.of("name", "from agent"));
            String id = mapper.readTree(text(created)).path("id").asString();

            var bad = Map.of("schemaVersion", 1, "nodes", new Object[] {
                    Map.of("id", "root", "parent", "", "type", "script", "props", Map.of())});
            var rejected = call(client, "save_screen", Map.of("screenId", id, "document", bad));
            assertTrue(rejected.isError());
            assertTrue(text(rejected).contains("unknown type"));

            var good = Map.of("schemaVersion", 1, "nodes", new Object[] {
                    Map.of("id", "root", "parent", "", "type", "column", "props", Map.of())});
            var saved = call(client, "save_screen", Map.of("screenId", id, "document", good));
            assertFalse(saved.isError(), text(saved));
            assertTrue(text(call(client, "get_screen", Map.of("screenId", id))).contains("\"agent\""));
        }
    }

    @Test
    void requestsFromAWebPageAreRefused() throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/mcp"))
                .header("Origin", "https://attacker.example")
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}"))
                .build();
        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        assertEquals(403, response.statusCode());
    }

    private static McpSchema.CallToolResult call(io.modelcontextprotocol.client.McpSyncClient client,
                                                 String tool, Map<String, Object> args) {
        return client.callTool(new McpSchema.CallToolRequest(tool, args));
    }

    private static String text(McpSchema.CallToolResult result) {
        return ((McpSchema.TextContent) result.content().get(0)).text();
    }
}
