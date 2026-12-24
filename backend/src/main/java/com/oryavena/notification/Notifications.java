package com.oryavena.notification;

import com.oryavena.security.CurrentUser;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/** In-app only; SMS, email and push are not connected. Messages never carry clinical detail. */
@RestController
@RequestMapping("/api/v1/me/notifications")
public class Notifications {
    private final JdbcClient db;

    public Notifications(JdbcClient db) {
        this.db = db;
    }

    public void send(UUID userId, String message, String link) {
        db.sql("insert into notification(id, user_id, message, link) values (?,?,?,?)")
                .params(UUID.randomUUID(), userId, message, link).update();
    }

    @GetMapping
    List<Map<String, Object>> mine() {
        return db.sql("""
                        select id, message, link, created_at "createdAt", read_at is not null "read"
                        from notification where user_id = ? order by created_at desc limit 50""")
                .param(CurrentUser.get().userId()).query().listOfRows();
    }

    @PostMapping("/read")
    void readAll() {
        db.sql("update notification set read_at = now() where user_id = ? and read_at is null")
                .param(CurrentUser.get().userId()).update();
    }
}
