package dev.sdui;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.DigestUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * What a mobile app calls. A slot is a fixed place in the app, such as "home"; which screen fills
 * it can change without releasing the app.
 */
@RestController
@RequestMapping("/api")
public class DeliveryController {
    public record Assign(String slug) {}

    private final ScreenService screens;
    private final DataFetcher data;
    private final JsonMapper mapper;

    public DeliveryController(ScreenService screens, DataFetcher data, JsonMapper mapper) {
        this.screens = screens;
        this.data = data;
        this.mapper = mapper;
    }

    @GetMapping("/slots")
    List<ScreenRepository.Slot> slots() {
        return screens.slots();
    }

    @PutMapping("/slots/{name}")
    ScreenRepository.Slot assign(@PathVariable String name, @RequestBody Assign body) {
        return screens.assign(name, body.slug());
    }

    @DeleteMapping("/slots/{name}")
    ResponseEntity<Void> clear(@PathVariable String name) {
        screens.clear(name);
        return ResponseEntity.noContent().build();
    }

    /** DivKit JSON. The ETag covers the content, so it changes when the screen or its data does. */
    @GetMapping(value = "/delivery/{slot}", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> deliver(@PathVariable String slot,
                                   @RequestHeader(value = "If-None-Match", required = false) String ifNoneMatch) {
        return deliverScreen(screens.inSlot(slot), slot, ifNoneMatch);
    }

    /** The same, by public name, so that a navigate action can open the next screen of the app. */
    @GetMapping(value = "/delivery/screens/{slug}", produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> deliverByName(@PathVariable String slug,
                                         @RequestHeader(value = "If-None-Match", required = false) String ifNoneMatch) {
        return deliverScreen(screens.published(slug), slug, ifNoneMatch);
    }

    private ResponseEntity<String> deliverScreen(ScreenRepository.Published published, String logId, String ifNoneMatch) {
        UiDocument document = published.document();
        var values = document.dataUrl() == null ? null : data.fetchOrLastGood(document.dataUrl());
        String body = mapper.writeValueAsString(DivKitExporter.export(document, values, logId));
        String etag = "\"" + DigestUtils.md5DigestAsHex(body.getBytes(StandardCharsets.UTF_8)) + "\"";
        if (etag.equals(ifNoneMatch)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).build();
        }
        return ResponseEntity.ok().eTag(etag).cacheControl(CacheControl.noCache())
                .contentType(MediaType.APPLICATION_JSON).body(body);
    }
}
