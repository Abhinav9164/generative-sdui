package dev.sdui;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "sdui.mock=true", "sdui.mock-delay-ms=0", "spring.datasource.url=jdbc:h2:mem:test;DB_CLOSE_DELAY=-1"})
class ApiTest {
    @LocalServerPort
    int port;

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper mapper = JsonMapper.builder().build();

    private HttpResponse<String> post(String path, String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path, String ifNoneMatch) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (ifNoneMatch != null) request.header("If-None-Match", ifNoneMatch);
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void generateStreamsNodesAndSavesAVersion() throws Exception {
        String id = mapper.readTree(post("/api/screens", "{\"name\":\"t\"}").body()).path("id").asString();

        var stream = post("/api/screens/" + id + "/generations", "{\"prompt\":\"login\"}");
        assertEquals(200, stream.statusCode());
        assertTrue(stream.body().contains("event:node"));
        assertTrue(stream.body().contains("event:done"));

        var versions = http.send(HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + port + "/api/screens/" + id + "/versions")).build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(1, mapper.readTree(versions.body()).size());

        String publish = "/api/screens/" + id + "/publish";
        assertEquals(400, post(publish, "{\"version\":1,\"slug\":\"Bad Slug\"}").statusCode());
        assertEquals(404, post(publish, "{\"version\":9,\"slug\":\"home\"}").statusCode());
        assertEquals(200, post(publish, "{\"version\":1,\"slug\":\"home\"}").statusCode());

        var view = get("/api/published/home", null);
        assertEquals(200, view.statusCode());
        String etag = view.headers().firstValue("etag").orElseThrow();
        assertEquals(304, get("/api/published/home", etag).statusCode());
        assertEquals(404, get("/api/published/missing", null).statusCode());

        String other = mapper.readTree(post("/api/screens", "{\"name\":\"o\"}").body()).path("id").asString();
        post("/api/screens/" + other + "/generations", "{\"prompt\":\"login\"}");
        assertEquals(409, post("/api/screens/" + other + "/publish", "{\"version\":1,\"slug\":\"home\"}").statusCode());

        assertEquals(400, post("/api/screens/" + id + "/import", "{\"nope\":1}").statusCode());
        assertEquals(400, post("/api/screens/" + id + "/generations",
                "{\"prompt\":\"x\",\"imageBase64\":\"aGVsbG8=\",\"imageType\":\"image/png\"}").statusCode());
    }

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void aSlotDeliversThePublishedScreenAsDivKit() throws Exception {
        String id = mapper.readTree(post("/api/screens", "{\"name\":\"d\"}").body()).path("id").asString();
        String first = "{\"schemaVersion\":1,\"nodes\":[{\"id\":\"r\",\"parent\":\"\",\"type\":\"column\"},"
                + "{\"id\":\"t\",\"parent\":\"r\",\"type\":\"text\",\"props\":{\"value\":\"First\"}}]}";
        post("/api/screens/" + id + "/import", first);

        assertEquals(404, send("PUT", "/api/slots/home", "{\"slug\":\"not-published\"}").statusCode());
        post("/api/screens/" + id + "/publish", "{\"version\":1,\"slug\":\"delivered\"}");
        assertEquals(400, send("PUT", "/api/slots/Bad%20Name", "{\"slug\":\"delivered\"}").statusCode());
        assertEquals(200, send("PUT", "/api/slots/home", "{\"slug\":\"delivered\"}").statusCode());

        var delivered = get("/api/delivery/home", null);
        assertEquals(200, delivered.statusCode());
        var card = mapper.readTree(delivered.body()).path("card");
        assertEquals("home", card.path("log_id").asString());
        assertEquals("First", card.path("states").get(0).path("div").path("items").get(0).path("text").asString());
        String etag = delivered.headers().firstValue("etag").orElseThrow();
        assertEquals(304, get("/api/delivery/home", etag).statusCode());

        // Publishing a new version changes what the slot delivers, with no change to the slot.
        post("/api/screens/" + id + "/import", first.replace("First", "Second"));
        post("/api/screens/" + id + "/publish", "{\"version\":2,\"slug\":\"delivered\"}");
        var updated = get("/api/delivery/home", etag);
        assertEquals(200, updated.statusCode());
        assertTrue(updated.body().contains("Second"));
        assertEquals(2, mapper.readTree(get("/api/slots", null).body()).get(0).path("version").asInt());

        assertEquals(204, send("DELETE", "/api/slots/home", "").statusCode());
        assertEquals(404, get("/api/delivery/home", null).statusCode());
    }

    @Test
    void aPublishedScreenCanBeDeliveredByItsPublicName() throws Exception {
        String id = mapper.readTree(post("/api/screens", "{\"name\":\"n\"}").body()).path("id").asString();
        post("/api/screens/" + id + "/import", "{\"schemaVersion\":1,\"nodes\":[{\"id\":\"r\",\"parent\":\"\",\"type\":\"column\"},"
                + "{\"id\":\"b\",\"parent\":\"r\",\"type\":\"button\",\"props\":{\"label\":\"Watch\","
                + "\"action\":{\"type\":\"navigate\",\"value\":\"watch-page\"}}}]}");
        post("/api/screens/" + id + "/publish", "{\"version\":1,\"slug\":\"home-page\"}");

        var delivered = get("/api/delivery/screens/home-page", null);
        assertEquals(200, delivered.statusCode());
        assertTrue(delivered.body().contains("sdui://navigate?value=watch-page"));
        assertEquals(404, get("/api/delivery/screens/nowhere", null).statusCode());
    }

    @Test
    void thereIsALimitOnHowManyProjectsAreKept() throws Exception {
        String[] ids = new String[200];
        try {
            for (int i = 0; i < 200; i++) {
                ids[i] = String.format("00000000-0000-0000-0000-%012d", i);
                assertEquals(204, send("PUT", "/api/projects/" + ids[i], "{\"name\":\"p\",\"state\":{\"stage\":\"brief\"}}").statusCode());
            }
            String extra = "00000000-0000-0000-0000-999999999999";
            assertEquals(400, send("PUT", "/api/projects/" + extra, "{\"name\":\"p\",\"state\":{}}").statusCode());
            // A project that exists can still be saved again.
            assertEquals(204, send("PUT", "/api/projects/" + ids[5], "{\"name\":\"q\",\"state\":{}}").statusCode());
            assertEquals(false, mapper.readTree(get("/api/info", null).body()).path("demo").asBoolean());
        } finally {
            // The tests share one database.
            for (String id : ids) if (id != null) send("DELETE", "/api/projects/" + id, "");
        }
    }

    @Test
    void projectsCanBeSavedListedRenamedAndDeleted() throws Exception {
        String path = "/api/projects/11111111-1111-1111-1111-111111111111";
        String state = "{\"stage\":\"design\",\"prompt\":\"shop\"}";
        assertEquals(400, send("PUT", "/api/projects/nope", "{\"name\":\"a\",\"state\":" + state + "}").statusCode());
        assertEquals(400, send("PUT", path, "{\"name\":\" \",\"state\":" + state + "}").statusCode());
        assertEquals(204, send("PUT", path, "{\"name\":\"Shop\",\"state\":" + state + "}").statusCode());
        assertEquals(204, send("PUT", path, "{\"name\":\"Store\",\"state\":" + state + "}").statusCode());

        var list = mapper.readTree(get("/api/projects", null).body());
        assertEquals(1, list.size());
        assertEquals("Store", list.get(0).path("name").asString());
        assertEquals("design", list.get(0).path("stage").asString());
        assertEquals("shop", mapper.readTree(get(path, null).body()).path("state").path("prompt").asString());

        assertEquals(204, send("DELETE", path, "").statusCode());
        assertEquals(404, get(path, null).statusCode());
        assertEquals(404, send("DELETE", path, "").statusCode());
    }

    @Test
    void theStagedFlowRunsOneStageAtATime() throws Exception {
        var asked = mapper.readTree(post("/api/workflow/clarify", "{\"prompt\":\"checkout\"}").body());
        assertEquals(2, asked.path("questions").size());

        var prd = mapper.readTree(post("/api/workflow/requirements", "{\"prompt\":\"checkout\"}").body());
        String requirements = mapper.writeValueAsString(prd.path("requirements"));
        assertEquals("R1", prd.path("requirements").get(0).path("id").asString());

        // Skipping ahead is refused.
        assertEquals(400, post("/api/workflow/design", "{\"prompt\":\"checkout\"}").statusCode());
        var design = post("/api/workflow/design",
                "{\"prompt\":\"checkout\",\"requirements\":" + requirements + "}");
        assertEquals(200, design.statusCode());

        String id = mapper.readTree(post("/api/screens", "{\"name\":\"s\"}").body()).path("id").asString();
        var built = post("/api/screens/" + id + "/build", "{\"prompt\":\"checkout\",\"requirements\":"
                + requirements + ",\"design\":" + design.body() + "}");
        assertTrue(built.body().contains("event:done"), built.body());

        String document = mapper.writeValueAsString(
                mapper.readTree(get("/api/screens/" + id + "/versions", null).body()).get(0).path("document"));
        var report = mapper.readTree(post("/api/workflow/test", "{\"prompt\":\"checkout\",\"requirements\":"
                + requirements + ",\"document\":" + document + "}").body());
        assertEquals(3, report.path("checks").size());
        assertTrue(report.path("approved").asBoolean(), report.toString());
    }
}
