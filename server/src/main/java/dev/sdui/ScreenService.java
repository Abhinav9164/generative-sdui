package dev.sdui;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.regex.Pattern;

/**
 * The rules for creating, saving and publishing screens. Every caller (REST now, other
 * integrations later) goes through here, so nothing is stored without being validated.
 */
@Service
public class ScreenService {
    private static final Pattern SLUG = Pattern.compile("[a-z0-9]+(-[a-z0-9]+)*");

    public record Saved(ScreenRepository.Version version, List<String> unsupported) {}

    private final ScreenRepository screens;
    private final JsonMapper mapper;

    public ScreenService(ScreenRepository screens, JsonMapper mapper) {
        this.screens = screens;
        this.mapper = mapper;
    }

    public List<ScreenRepository.Screen> list() {
        return screens.list();
    }

    public ScreenRepository.Screen create(String name) {
        String clean = name == null || name.isBlank() ? "Untitled" : name.strip();
        return screens.create(clean.substring(0, Math.min(clean.length(), 200)));
    }

    public List<ScreenRepository.Version> versions(String screenId) {
        require(screenId);
        return screens.versions(screenId);
    }

    public void require(String screenId) {
        if (!screens.exists(screenId)) throw new NotFoundException("No such screen");
    }

    /** Imports our own format or a DivKit document without calling an LLM. */
    public Saved importJson(String screenId, JsonNode json) {
        require(screenId);
        if (DivKitConverter.looksLikeDivKit(json)) {
            var result = DivKitConverter.convert(json);
            return new Saved(screens.addVersion(screenId, result.document(), "DivKit import", "divkit"),
                    result.unsupported());
        }
        return new Saved(screens.addVersion(screenId, validate(json), "JSON import", "json"), List.of());
    }

    /** Saves a document written by someone else, such as an AI agent, only if it is valid. */
    public ScreenRepository.Version save(String screenId, JsonNode json, String note, String sourceType) {
        require(screenId);
        return screens.addVersion(screenId, validate(json), note, sourceType);
    }

    /** Checks a document in our format and returns it normalised, or throws with every problem. */
    public UiDocument validate(JsonNode json) {
        if (!json.path("nodes").isArray() || json.path("schemaVersion").asInt(0) != UiDocument.CURRENT_VERSION) {
            throw new GenerationException("Expected a DivKit document, or {schemaVersion: 1, nodes: [...]}");
        }
        NodeValidator validator = new NodeValidator();
        for (JsonNode node : json.path("nodes")) {
            if (!node.isObject()) throw new GenerationException("Every node must be an object");
            try {
                validator.accept(mapper.treeToValue(node, UiNode.class));
            } catch (JacksonException e) {
                throw new GenerationException("A node has the wrong shape");
            }
        }
        if (!validator.errors().isEmpty()) {
            throw new GenerationException(String.join("; ", validator.errors()));
        }
        String dataUrl = json.path("dataUrl").asString("");
        if (!dataUrl.isEmpty() && !dataUrl.startsWith("https://")) {
            throw new GenerationException("dataUrl must be an https address");
        }
        return validator.document().withDataUrl(dataUrl);
    }

    /** Makes one version public under a slug. Publishing an older version is a rollback. */
    public ScreenRepository.Published publish(String screenId, int version, String slug) {
        require(screenId);
        if (slug == null || slug.length() > 60 || !SLUG.matcher(slug).matches()) {
            throw new GenerationException("Use up to 60 lowercase letters, digits and single hyphens");
        }
        if (screens.versions(screenId).stream().noneMatch(v -> v.number() == version)) {
            throw new NotFoundException("No such version");
        }
        try {
            screens.publish(screenId, version, slug);
        } catch (DuplicateKeyException e) {
            throw new ConflictException("Another screen already uses that name");
        }
        return published(slug);
    }

    public List<ScreenRepository.Slot> slots() {
        return screens.slots();
    }

    /** Puts a published screen into a slot of the app, replacing what was there. */
    public ScreenRepository.Slot assign(String name, String slug) {
        if (name == null || name.length() > 60 || !SLUG.matcher(name).matches()) {
            throw new GenerationException("Use up to 60 lowercase letters, digits and single hyphens");
        }
        published(slug);
        screens.assign(name, slug);
        return screens.slot(name).orElseThrow(() -> new NotFoundException("Nothing is published there"));
    }

    public void clear(String name) {
        if (screens.clear(name) == 0) throw new NotFoundException("That slot is empty");
    }

    public ScreenRepository.Published inSlot(String name) {
        return published(screens.slot(name).orElseThrow(() -> new NotFoundException("That slot is empty")).slug());
    }

    public ScreenRepository.Published published(String slug) {
        return screens.published(slug).orElseThrow(() -> new NotFoundException("Nothing is published there"));
    }
}
