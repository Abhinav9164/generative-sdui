package dev.sdui;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

/** Runs a generation, validating nodes as they arrive, with one repair attempt. */
@Service
public class GenerationService {
    private static final Logger log = LoggerFactory.getLogger(GenerationService.class);

    public interface Listener {
        void node(UiNode node);

        /** Discard everything received so far; a new attempt is starting. */
        void reset();
    }

    public record Result(UiDocument document, List<String> unsupported) {}

    private final UiGenerator generator;
    private final JsonMapper mapper;

    public GenerationService(UiGenerator generator, JsonMapper mapper) {
        this.generator = generator;
        this.mapper = mapper;
    }

    public Result generate(GenerationRequest request, Listener listener) {
        List<String> errors = List.of();
        for (int attempt = 1; attempt <= 2; attempt++) {
            if (attempt > 1) listener.reset();
            NodeValidator validator = new NodeValidator();
            List<String> parseErrors = new ArrayList<>();
            List<String> unsupported = generator.generate(request, errors, json -> {
                try {
                    UiNode clean = validator.accept(mapper.readValue(json, UiNode.class));
                    if (clean != null) listener.node(clean);
                } catch (JacksonException e) {
                    parseErrors.add("a node was not valid JSON");
                }
            });
            errors = new ArrayList<>(validator.errors());
            errors.addAll(parseErrors);
            if (errors.isEmpty()) return new Result(validator.document(), unsupported);
            log.warn("Attempt {} rejected: {}", attempt, errors);
        }
        throw new GenerationException("The generated screen was invalid: " + errors.get(0));
    }
}
