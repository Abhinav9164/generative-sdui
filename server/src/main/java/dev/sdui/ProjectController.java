package dev.sdui;

import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Keeps Studio projects, so they survive the browser and can be reopened. The state belongs to the
 * web app and is stored as given; screens inside it are still validated when imported or published.
 */
@RestController
@RequestMapping("/api/projects")
public class ProjectController {
    private static final Pattern ID = Pattern.compile("[0-9a-fA-F-]{36}");
    /** Room for an attached screenshot. */
    private static final int MAX_STATE = 8_000_000;
    /** A public server must not fill its disk with projects. */
    private static final int MAX_PROJECTS = 200;

    public record Summary(String id, String name, String stage, String updatedAt) {}

    public record Saved(String name, JsonNode state) {}

    private final JdbcClient jdbc;
    private final JsonMapper mapper;

    public ProjectController(JdbcClient jdbc, JsonMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    /** Newest first, without the state, which can be large. */
    @GetMapping
    List<Summary> list() {
        return jdbc.sql("select id, name, stage, updated_at from project order by updated_at desc")
                .query((rs, i) -> new Summary(rs.getString("id"), rs.getString("name"), rs.getString("stage"),
                        rs.getTimestamp("updated_at").toInstant().toString()))
                .list();
    }

    @GetMapping("/{id}")
    Saved get(@PathVariable String id) {
        return jdbc.sql("select name, state from project where id = ?").param(id)
                .query((rs, i) -> new Saved(rs.getString("name"), mapper.readTree(rs.getString("state"))))
                .optional()
                .orElseThrow(() -> new NotFoundException("No such project"));
    }

    @PutMapping("/{id}")
    ResponseEntity<Void> save(@PathVariable String id, @RequestBody Saved body) {
        if (!ID.matcher(id).matches()) throw new GenerationException("Invalid project id");
        String name = body.name() == null ? "" : body.name().strip();
        if (name.isEmpty() || name.length() > 200) throw new GenerationException("Give a name up to 200 characters");
        if (body.state() == null || !body.state().isObject()) throw new GenerationException("Invalid project");
        String state = mapper.writeValueAsString(body.state());
        if (state.length() > MAX_STATE) throw new GenerationException("This project is too large to save");
        boolean isNew = jdbc.sql("select count(*) from project where id = ?").param(id).query(Integer.class).single() == 0;
        if (isNew && jdbc.sql("select count(*) from project").query(Integer.class).single() >= MAX_PROJECTS) {
            throw new GenerationException("Too many projects. Delete some first.");
        }
        String stage = body.state().path("stage").asString("brief");
        jdbc.sql("merge into project(id, name, stage, state, updated_at) key(id) values (?, ?, ?, ?, ?)")
                .params(id, name, stage.substring(0, Math.min(stage.length(), 20)), state,
                        Timestamp.from(Instant.now()))
                .update();
        return ResponseEntity.noContent().build();
    }

    /** Removes the project only. Anything it published stays live. */
    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable String id) {
        if (jdbc.sql("delete from project where id = ?").param(id).update() == 0) {
            throw new NotFoundException("No such project");
        }
        return ResponseEntity.noContent().build();
    }
}
