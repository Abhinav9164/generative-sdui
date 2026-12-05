package dev.sdui;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public class ScreenRepository {
    public record Screen(String id, String name) {}

    public record Published(String slug, int version, UiDocument document) {}

    /** version is the one the slot currently delivers: the screen's published version. */
    public record Slot(String name, String slug, int version) {}

    public record Version(int number, UiDocument document, String prompt, String sourceType) {}

    private final JdbcClient jdbc;
    private final JsonMapper mapper;

    public ScreenRepository(JdbcClient jdbc, JsonMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public Screen create(String name) {
        Screen screen = new Screen(UUID.randomUUID().toString(), name);
        jdbc.sql("insert into screen(id, name) values (?, ?)").params(screen.id(), screen.name()).update();
        return screen;
    }

    public List<Screen> list() {
        return jdbc.sql("select id, name from screen order by created_at desc")
                .query((rs, i) -> new Screen(rs.getString("id"), rs.getString("name"))).list();
    }

    public boolean exists(String id) {
        return jdbc.sql("select count(*) from screen where id = ?").param(id).query(Integer.class).single() > 0;
    }

    @Transactional
    public Version addVersion(String screenId, UiDocument document, String prompt, String sourceType) {
        // Lock the screen row so concurrent saves cannot pick the same number.
        jdbc.sql("select id from screen where id = ? for update").param(screenId).query(String.class).single();
        int number = jdbc.sql("select coalesce(max(number), 0) + 1 from screen_version where screen_id = ?")
                .param(screenId).query(Integer.class).single();
        String saved = prompt.length() > 4000 ? prompt.substring(0, 4000) : prompt;
        jdbc.sql("insert into screen_version(screen_id, number, document, prompt, source_type) values (?, ?, ?, ?, ?)")
                .params(screenId, number, mapper.writeValueAsString(document), saved, sourceType).update();
        return new Version(number, document, saved, sourceType);
    }

    public void publish(String screenId, int version, String slug) {
        jdbc.sql("update screen set slug = ?, published_version = ? where id = ?")
                .params(slug, version, screenId).update();
    }

    public Optional<Published> published(String slug) {
        return jdbc.sql("""
                        select s.slug, v.number, v.document from screen s
                        join screen_version v on v.screen_id = s.id and v.number = s.published_version
                        where s.slug = ?""").param(slug)
                .query((rs, i) -> new Published(rs.getString("slug"), rs.getInt("number"),
                        mapper.readValue(rs.getString("document"), UiDocument.class)))
                .optional();
    }

    private static final String SLOTS = """
            select t.name, s.slug, s.published_version from slot t join screen s on s.id = t.screen_id""";

    public List<Slot> slots() {
        return jdbc.sql(SLOTS + " order by t.name").query(this::toSlot).list();
    }

    public Optional<Slot> slot(String name) {
        return jdbc.sql(SLOTS + " where t.name = ?").param(name).query(this::toSlot).optional();
    }

    /** The slot follows the screen, so publishing that screen again updates what the slot delivers. */
    public void assign(String name, String slug) {
        jdbc.sql("merge into slot(name, screen_id) key(name) select ?, id from screen where slug = ?")
                .params(name, slug).update();
    }

    public int clear(String name) {
        return jdbc.sql("delete from slot where name = ?").param(name).update();
    }

    private Slot toSlot(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new Slot(rs.getString("name"), rs.getString("slug"), rs.getInt("published_version"));
    }

    public List<Version> versions(String screenId) {
        return jdbc.sql("select * from screen_version where screen_id = ? order by number desc").param(screenId)
                .query((rs, i) -> new Version(rs.getInt("number"),
                        mapper.readValue(rs.getString("document"), UiDocument.class),
                        rs.getString("prompt"), rs.getString("source_type")))
                .list();
    }
}
