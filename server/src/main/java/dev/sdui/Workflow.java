package dev.sdui;

import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The staged process: questions, requirements, design, build, QA. Each call does one stage and
 * returns; nothing advances on its own. The caller shows the result and the user decides whether to
 * approve it, so every stage receives the approved output of the earlier ones.
 */
@Service
public class Workflow {
    public static final int MAX_QUESTION_ROUNDS = 2;
    private static final Pattern BINDING = Pattern.compile("\\{\\{([A-Za-z0-9_.-]+)}}");

    public record Answer(String question, String answer) {}

    public record Requirement(String id, String text) {}

    /** What the client sends. Each stage uses the parts it needs. */
    public record Input(String prompt, String imageBase64, String imageType, String apiUrl, List<Answer> answers,
                        Integer round, List<Requirement> requirements, JsonNode design, String feedback,
                        UiDocument document, String screenGoal, List<OtherScreen> screens) {}

    /** Another screen of the same app. A navigate action uses the public name as its value. */
    public record OtherScreen(String slug, String title) {}

    public record Question(String question, List<String> options) {}

    public record Clarification(String summary, List<Question> questions) {}

    public record Prd(String summary, String title, List<Requirement> requirements, List<String> outOfScope) {}

    public record Check(String id, String requirement, boolean passed, String how, String finding) {}

    /** A check done by code rather than by a model. */
    public record Automatic(String name, boolean passed, String detail) {}

    public record Report(String summary, List<Check> checks, List<Automatic> automatic, boolean approved) {}

    private final UiGenerator generator;
    private final DataFetcher data;
    private final ScreenService screens;
    private final JsonMapper mapper;

    public Workflow(UiGenerator generator, DataFetcher data, ScreenService screens, JsonMapper mapper) {
        this.generator = generator;
        this.data = data;
        this.screens = screens;
        this.mapper = mapper;
    }

    public Clarification clarify(Input in) {
        // The limit is enforced here so the questions cannot go on for ever.
        if (in.round() != null && in.round() >= MAX_QUESTION_ROUNDS) {
            return new Clarification("I have what I need to write the requirements.", List.of());
        }
        JsonNode answer = consult(AgentRole.CLARIFY, task(in, fields(in)), in);
        List<Question> questions = new ArrayList<>();
        for (JsonNode q : answer.path("questions")) {
            String text = q.path("question").asString("");
            if (!text.isBlank() && questions.size() < 5) {
                questions.add(new Question(text, strings(q.path("options"), 4)));
            }
        }
        return new Clarification(answer.path("summary").asString(""), questions);
    }

    public Prd requirements(Input in) {
        String task = task(in, fields(in));
        if (!list(in.requirements()).isEmpty()) {
            task += "\nCurrent requirements:\n" + numbered(in.requirements()) + change(in);
        }
        JsonNode answer = consult(AgentRole.PRD, task, in);
        List<Requirement> requirements = new ArrayList<>();
        for (String text : strings(answer.path("requirements"), 10)) {
            requirements.add(new Requirement("R" + (requirements.size() + 1), text));
        }
        if (requirements.isEmpty()) throw new GenerationException("The product manager wrote no requirements");
        return new Prd(answer.path("summary").asString(""), answer.path("title").asString("Screen"),
                requirements, strings(answer.path("outOfScope"), 8));
    }

    /** Returns the design as the model shaped it: summary and sections of elements. */
    public JsonNode design(Input in) {
        requireRequirements(in);
        String task = task(in, fields(in)) + "\nApproved requirements:\n" + numbered(in.requirements());
        if (in.design() != null && !in.design().isNull()) {
            task += "\nCurrent design:\n" + mapper.writeValueAsString(in.design()) + change(in);
        }
        return consult(AgentRole.DESIGNER, task, in);
    }

    /** Everything the developer is told besides the prompt. in.document() is the screen being changed. */
    public String buildContext(Input in) {
        requireRequirements(in);
        if (in.design() == null || in.design().isNull()) {
            throw new GenerationException("Approve a design before building");
        }
        return fields(in) + "\n" + answers(in) + screenContext(in)
                + "Approved requirements (satisfy every one):\n" + numbered(in.requirements())
                + "Approved design:\n" + mapper.writeValueAsString(in.design()) + change(in);
    }

    public Report test(Input in) {
        requireRequirements(in);
        if (in.document() == null) throw new GenerationException("There is no screen to test");
        // Rejects anything a client could not render.
        UiDocument document = screens.validate(mapper.valueToTree(in.document()));
        JsonNode api = in.apiUrl() == null ? null : data.fetch(in.apiUrl());
        String fields = api == null ? "" : "API fields available for binding:\n" + DataFetcher.describe(api);

        // QA judges the built screen, so it does not need the reference image.
        var text = new GenerationRequest(in.prompt(), null, null, null);
        JsonNode answer = generator.consult(AgentRole.QA, "Request: " + in.prompt() + "\n" + fields
                + "\nRequirements:\n" + numbered(in.requirements())
                + "Screen:\n" + mapper.writeValueAsString(document), text);

        Map<String, JsonNode> byId = new LinkedHashMap<>();
        answer.path("checks").forEach(check -> byId.putIfAbsent(check.path("id").asString(""), check));
        // One result per requirement, whatever the model returned. Unchecked never counts as passed.
        List<Check> checks = in.requirements().stream().map(r -> {
            JsonNode found = byId.get(r.id());
            if (found == null) return new Check(r.id(), r.text(), false, "", "QA did not check this requirement");
            return new Check(r.id(), r.text(), found.path("passed").asBoolean(false),
                    found.path("how").asString(""), found.path("finding").asString(""));
        }).toList();
        List<Automatic> automatic = automaticChecks(document, api);
        boolean approved = checks.stream().allMatch(Check::passed) && automatic.stream().allMatch(Automatic::passed);
        return new Report(answer.path("summary").asString(""), checks, automatic, approved);
    }

    /** Facts that code can establish for certain. api is null when the screen has no data source. */
    List<Automatic> automaticChecks(UiDocument document, JsonNode api) {
        List<String> deadButtons = new ArrayList<>();
        List<String> duplicates = new ArrayList<>();
        List<String> unbound = new ArrayList<>();
        Set<String> names = new HashSet<>();
        Map<String, UiNode> byId = new LinkedHashMap<>();
        for (UiNode node : document.nodes()) {
            byId.put(node.id(), node);
            JsonNode props = mapper.valueToTree(node.props());
            if (node.type().equals("button") && props.path("action").path("type").asString("none").equals("none")) {
                deadButtons.add(node.id());
            }
            if (node.type().equals("textInput") || node.type().equals("checkbox")) {
                String name = props.path("name").asString("");
                if (name.isEmpty() || !names.add(name)) duplicates.add(node.id());
            }
            Matcher binding = BINDING.matcher(mapper.writeValueAsString(node.props()));
            while (binding.find()) {
                if (!resolves(binding.group(1), node, byId, api)) unbound.add(node.id() + " → " + binding.group(1));
            }
            String repeat = props.path("repeat").asString("");
            if (!repeat.isEmpty()) {
                JsonNode target = follow(repeat, node, byId, api);
                if (target == null || !target.isArray()) unbound.add(node.id() + " → repeat " + repeat);
            }
        }
        return List.of(
                new Automatic("Screen passes the component rules", true, document.nodes().size() + " elements"),
                result("Every button has an action", deadButtons),
                result("Form fields have unique names", duplicates),
                result("Data bindings exist in the API response", unbound));
    }

    private static Automatic result(String name, List<String> problems) {
        return new Automatic(name, problems.isEmpty(), String.join(", ", problems));
    }

    private boolean resolves(String path, UiNode node, Map<String, UiNode> byId, JsonNode api) {
        return follow(path, node, byId, api) != null;
    }

    /** Follows a path such as data.results.0.name, or item.name inside a repeating container. */
    private JsonNode follow(String path, UiNode node, Map<String, UiNode> byId, JsonNode api) {
        String[] keys = path.split("\\.");
        JsonNode value = null;
        if (keys[0].equals("data")) {
            value = api;
        } else if (keys[0].equals("item")) {
            // The nearest repeating ancestor decides what item means; its first entry stands for all.
            for (UiNode up = byId.get(node.parent()); up != null; up = byId.get(up.parent())) {
                Object repeat = up.props().get("repeat");
                if (repeat instanceof String list && !list.isEmpty()) {
                    JsonNode items = follow(list, up, byId, api);
                    value = items != null && items.isArray() && !items.isEmpty() ? items.get(0) : null;
                    break;
                }
            }
        }
        for (int i = 1; i < keys.length && value != null; i++) {
            if (value.isArray()) {
                value = keys[i].matches("\\d{1,4}") ? value.get(Integer.parseInt(keys[i])) : null;
            } else {
                value = value.get(keys[i]);
            }
        }
        return value;
    }

    private JsonNode consult(AgentRole role, String task, Input in) {
        var request = new GenerationRequest(in.prompt(), null, in.imageBase64(), in.imageType());
        return generator.consult(role, task, request);
    }

    private String fields(Input in) {
        return in.apiUrl() == null ? ""
                : "API fields available for binding:\n" + DataFetcher.describe(data.fetch(in.apiUrl()));
    }

    private static String task(Input in, String fields) {
        return "Request: " + in.prompt() + "\n" + fields + "\n" + answers(in);
    }

    private static String answers(Input in) {
        if (list(in.answers()).isEmpty()) return "";
        StringBuilder out = new StringBuilder("Answers from the user:\n");
        in.answers().forEach(a -> out.append("- ").append(a.question()).append(" -> ").append(a.answer()).append('\n'));
        return out.toString();
    }

    /** What a screen needs to know about the rest of the app so that its buttons can lead there. */
    private static String screenContext(Input in) {
        StringBuilder out = new StringBuilder();
        if (in.screenGoal() != null && !in.screenGoal().isBlank()) {
            out.append("This request is for ONE screen of a multi-screen app. Build only this screen: ")
                    .append(in.screenGoal().strip()).append('\n');
        }
        if (!list(in.screens()).isEmpty()) {
            out.append("The app's screens. To open one from a button, use the action navigate with its public name as the value:\n");
            in.screens().forEach(s -> out.append("- ").append(s.slug()).append(": ").append(s.title()).append('\n'));
        }
        return out.toString();
    }

    private static String change(Input in) {
        return in.feedback() == null || in.feedback().isBlank() ? ""
                : "\nThe user did not approve it and asked for this change: " + in.feedback() + "\n";
    }

    private static void requireRequirements(Input in) {
        if (list(in.requirements()).isEmpty()) throw new GenerationException("Approve the requirements first");
    }

    private static String numbered(List<Requirement> requirements) {
        StringBuilder out = new StringBuilder();
        requirements.forEach(r -> out.append(r.id()).append(". ").append(r.text()).append('\n'));
        return out.toString();
    }

    private static <T> List<T> list(List<T> value) {
        return value == null ? List.of() : value;
    }

    private static List<String> strings(JsonNode array, int max) {
        List<String> out = new ArrayList<>();
        array.forEach(item -> {
            String text = item.asString("");
            if (!text.isBlank() && out.size() < max) out.add(text);
        });
        return out;
    }
}
