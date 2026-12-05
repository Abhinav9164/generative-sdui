package dev.sdui;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;

import java.util.function.Function;

/** One endpoint per stage that needs an answer in one piece. Building streams, see ScreenController. */
@RestController
@RequestMapping("/api/workflow")
public class WorkflowController {
    private static final Logger log = LoggerFactory.getLogger(WorkflowController.class);

    private final Workflow workflow;

    public WorkflowController(Workflow workflow) {
        this.workflow = workflow;
    }

    @PostMapping("/clarify")
    Workflow.Clarification clarify(@RequestBody Workflow.Input body) {
        return run(body, workflow::clarify);
    }

    @PostMapping("/requirements")
    Workflow.Prd requirements(@RequestBody Workflow.Input body) {
        return run(body, workflow::requirements);
    }

    @PostMapping("/design")
    JsonNode design(@RequestBody Workflow.Input body) {
        return run(body, workflow::design);
    }

    @PostMapping("/test")
    Workflow.Report test(@RequestBody Workflow.Input body) {
        return run(body, workflow::test);
    }

    private <T> T run(Workflow.Input body, Function<Workflow.Input, T> stage) {
        Workflow.Input input = Inputs.checked(body);
        try {
            return stage.apply(input);
        } catch (GenerationException e) {
            throw e;
        } catch (RuntimeException e) {
            log.error("Agent call failed", e);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The agent call failed");
        }
    }
}
