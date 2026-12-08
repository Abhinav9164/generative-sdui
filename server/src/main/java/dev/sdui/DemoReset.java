package dev.sdui;

import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** In demo mode anyone can change anything, so everything is emptied once a day. */
@Component
@ConditionalOnProperty(name = "sdui.demo", havingValue = "true")
public class DemoReset {
    private final JdbcClient jdbc;

    public DemoReset(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(cron = "${sdui.demo-reset-cron:0 0 4 * * *}")
    public void reset() {
        // Children first, because of the foreign keys.
        for (String table : new String[] {"slot", "screen_version", "project", "screen"}) {
            jdbc.sql("delete from " + table).update();
        }
        LoggerFactory.getLogger(getClass()).info("Demo data emptied");
    }
}
