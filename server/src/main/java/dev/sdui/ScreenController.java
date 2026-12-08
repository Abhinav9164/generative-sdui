package dev.sdui;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

@RestController
@RequestMapping("/api")
public class ScreenController {
    private static final Logger log = LoggerFactory.getLogger(ScreenController.class);

    public record NewScreen(String name) {}

    public record Publish(int version, String slug) {}

    public record Source(String url) {}

    private final ScreenRepository repository;
    private final ScreenService screens;
    private final GenerationService developer;
    private final Workflow workflow;
    private final DataFetcher data;
    private final UiGenerator generator;
    private final JsonMapper mapper;
    private final boolean demo;

    public ScreenController(ScreenRepository repository, ScreenService screens, GenerationService developer,
                            Workflow workflow, DataFetcher data,
                            UiGenerator generator, JsonMapper mapper,
                            @org.springframework.beans.factory.annotation.Value("${sdui.demo}") boolean demo) {
        this.demo = demo;
        this.repository = repository;
        this.screens = screens;
        this.developer = developer;
        this.workflow = workflow;
        this.data = data;
        this.generator = generator;
        this.mapper = mapper;
    }

    @GetMapping("/info")
    Map<String, Object> info() {
        return Map.of("generator", generator.name(), "demo", demo);
    }

    @GetMapping("/screens")
    List<ScreenRepository.Screen> list() {
        return screens.list();
    }

    @PostMapping("/screens")
    ScreenRepository.Screen create(@RequestBody NewScreen body) {
        return screens.create(body.name());
    }

    @GetMapping("/screens/{id}/versions")
    List<ScreenRepository.Version> versions(@PathVariable String id) {
        return screens.versions(id);
    }

    @PostMapping("/screens/{id}/publish")
    ScreenRepository.Published publish(@PathVariable String id, @RequestBody Publish body) {
        return screens.publish(id, body.version(), body.slug());
    }

    /** Fetches an API on the browser's behalf so the editor can preview bound data. */
    @PostMapping("/data/preview")
    JsonNode preview(@RequestBody Source body) {
        return data.fetch(body.url());
    }

    /** Live data for a published screen. Falls back to the last good response if the API fails. */
    @GetMapping("/published/{slug}/data")
    JsonNode publishedData(@PathVariable String slug) {
        String url = screens.published(slug).document().dataUrl();
        if (url == null) throw new NotFoundException("This screen has no data source");
        return data.fetchOrLastGood(url);
    }

    /** What clients render. The ETag lets them revalidate without downloading the screen again. */
    @GetMapping("/published/{slug}")
    ResponseEntity<ScreenRepository.Published> published(
            @PathVariable String slug,
            @RequestHeader(value = "If-None-Match", required = false) String ifNoneMatch) {
        var view = screens.published(slug);
        String etag = "\"" + view.slug() + "-" + view.version() + "\"";
        if (etag.equals(ifNoneMatch)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).build();
        }
        return ResponseEntity.ok().eTag(etag).cacheControl(CacheControl.noCache()).body(view);
    }

    /** Server-sent events: node*, then done or error. reset discards earlier nodes. */
    @PostMapping(value = "/screens/{id}/generations", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter generate(@PathVariable String id, @RequestBody GenerationRequest body) {
        screens.require(id);
        GenerationRequest request = checked(body);
        // The API is read first: a bad address should fail before the paid model call.
        return stream(id, request.prompt(), request.sourceType(), () -> request.apiUrl() == null ? request
                : request.withContext("API fields available for binding:\n"
                        + DataFetcher.describe(data.fetch(request.apiUrl()))));
    }

    /** The developer stage: builds the screen from approved requirements and design. */
    @PostMapping(value = "/screens/{id}/build", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter build(@PathVariable String id, @RequestBody Workflow.Input body) {
        screens.require(id);
        Workflow.Input in = Inputs.checked(body);
        UiDocument base = in.document() == null ? null : screens.validate(mapper.valueToTree(in.document()));
        return stream(id, in.prompt(), "studio", () -> new GenerationRequest(in.prompt(), base, in.imageBase64(),
                in.imageType(), in.apiUrl(), workflow.buildContext(in)));
    }

    private SseEmitter stream(String screenId, String prompt, String sourceType,
                              Supplier<GenerationRequest> request) {
        SseEmitter emitter = new SseEmitter(600_000L);
        Thread.startVirtualThread(() -> run(screenId, prompt, sourceType, request, emitter));
        return emitter;
    }

    private void run(String screenId, String prompt, String sourceType, Supplier<GenerationRequest> supplier,
                     SseEmitter emitter) {
        try {
            GenerationRequest request = supplier.get();
            var result = developer.generate(request, new GenerationService.Listener() {
                @Override
                public void node(UiNode node) {
                    send(emitter, "node", node);
                }

                @Override
                public void reset() {
                    send(emitter, "reset", Map.of());
                }
            });
            var version = repository.addVersion(screenId, result.document().withDataUrl(request.apiUrl()), prompt,
                    sourceType);
            send(emitter, "done", new ScreenService.Saved(version, result.unsupported()));
            emitter.complete();
        } catch (UncheckedIOException e) {
            log.info("Client disconnected: {}", e.getMessage());
        } catch (Exception e) {
            log.error("Generation failed", e);
            String message = e instanceof GenerationException
                    ? e.getMessage() : "Generation failed. See the server log.";
            try {
                send(emitter, "error", Map.of("message", message));
                emitter.complete();
            } catch (RuntimeException gone) {
                log.info("Could not report the error; client disconnected");
            }
        }
    }

    private void send(SseEmitter emitter, String event, Object data) {
        try {
            emitter.send(SseEmitter.event().name(event).data(mapper.writeValueAsString(data)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @PostMapping("/screens/{id}/import")
    ScreenService.Saved importJson(@PathVariable String id, @RequestBody JsonNode json) {
        return screens.importJson(id, json);
    }

    private GenerationRequest checked(GenerationRequest body) {
        String prompt = body.prompt() == null ? "" : body.prompt().strip();
        if (prompt.length() > 4000) throw bad("Prompt is too long");
        String apiUrl = body.apiUrl() == null || body.apiUrl().isBlank() ? null : body.apiUrl().strip();
        if (apiUrl == null && body.base() != null) apiUrl = body.base().dataUrl();
        var request = new GenerationRequest(prompt, body.base(), body.imageBase64(), body.imageType(), apiUrl, "");
        if (prompt.isEmpty() && !request.hasImage()) throw bad("Give a prompt or an image");
        if (request.hasImage()) Inputs.image(request.imageBase64(), request.imageType());
        if (request.base() != null) {
            NodeValidator validator = new NodeValidator();
            if (request.base().nodes() == null) throw bad("Invalid base screen");
            request.base().nodes().forEach(validator::accept);
            if (!validator.errors().isEmpty()) throw bad("Invalid base screen");
        }
        return request;
    }

    private static GenerationException bad(String message) {
        return new GenerationException(message);
    }
}
