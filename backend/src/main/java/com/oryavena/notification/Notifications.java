package com.oryavena.notification;

import com.oryavena.common.ApiException;
import com.oryavena.security.CurrentUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/** Always shown in the app; also queued for SMS or email if asked for. Messages never carry clinical detail. */
@RestController
@RequestMapping("/api/v1/me/notifications")
public class Notifications {
    record Preferences(boolean external, boolean reminders) {
    }

    private static final Logger log = LoggerFactory.getLogger(Notifications.class);

    private final JdbcClient db;
    private final MessageSender sender;

    public Notifications(JdbcClient db, MessageSender sender) {
        this.db = db;
        this.sender = sender;
    }

    public void send(UUID userId, String message, String link) {
        db.sql("insert into notification(id, user_id, message, link) values (?,?,?,?)")
                .params(UUID.randomUUID(), userId, message, link).update();
        if (sender.available()) {
            db.sql("""
                            insert into outbox(id, user_id, channel, message)
                            select ?, u.id, case when u.phone is not null then 'SMS' else 'EMAIL' end, ?
                            from app_user u join notification_preference p on p.user_id = u.id
                            where u.id = ? and p.external""").params(UUID.randomUUID(), message, userId).update();
        }
    }

    /** Skipped for people who turned reminders off. */
    public void remind(UUID userId, String message, String link) {
        if (db.sql("select count(*) from notification_preference where user_id = ? and not reminders").param(userId)
                .query(Integer.class).single() == 0) {
            send(userId, message, link);
        }
    }

    /** Delivery is at least once: a crash between sending and recording can repeat a message. */
    @Scheduled(fixedDelay = 30_000)
    void dispatch() {
        if (!sender.available()) {
            return;
        }
        var due = db.sql("""
                        update outbox set attempts = attempts + 1, next_attempt_at = now() + (attempts + 1) * interval '5 minutes'
                        where id in (select id from outbox where status = 'QUEUED' and next_attempt_at <= now()
                                     order by created_at limit 20 for update skip locked)
                        returning id, user_id, channel, message, attempts""").query().listOfRows();
        for (var m : due) {
            try {
                String to = db.sql("select case when ? = 'SMS' then phone else email end from app_user where id = ? and status = 'ACTIVE'")
                        .params(m.get("channel"), m.get("user_id")).query(String.class).single();
                sender.send((String) m.get("channel"), to, (String) m.get("message"));
                db.sql("update outbox set status = 'SENT', sent_at = now() where id = ?").param(m.get("id")).update();
            } catch (RuntimeException e) {
                log.warn("Message {} not delivered", m.get("id"));
                if ((Integer) m.get("attempts") >= 5) {
                    db.sql("update outbox set status = 'FAILED' where id = ?").param(m.get("id")).update();
                }
            }
        }
    }

    @GetMapping
    List<Map<String, Object>> mine() {
        return db.sql("""
                        select id, message, link, created_at "createdAt", read_at is not null "read"
                        from notification where user_id = ? order by created_at desc limit 50""")
                .param(CurrentUser.get().userId()).query().listOfRows();
    }

    @GetMapping("/unread")
    Map<String, Integer> unread() {
        return Map.of("count", db.sql("select count(*) from notification where user_id = ? and read_at is null")
                .param(CurrentUser.get().userId()).query(Integer.class).single());
    }

    @PostMapping("/read")
    void readAll() {
        db.sql("update notification set read_at = now() where user_id = ? and read_at is null")
                .param(CurrentUser.get().userId()).update();
    }

    @GetMapping("/preferences")
    Map<String, Object> preferences() {
        var saved = db.sql("select external, reminders from notification_preference where user_id = ?")
                .param(CurrentUser.get().userId()).query().listOfRows().stream().findFirst();
        Map<String, Object> out = new LinkedHashMap<>(saved.orElse(Map.of("external", false, "reminders", true)));
        out.put("externalAvailable", sender.available());
        return out;
    }

    @PutMapping("/preferences")
    void save(@RequestBody Preferences p) {
        if (p.external() && !sender.available()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "NO_PROVIDER", "SMS and email are not connected yet.",
                    "You will see notifications in the app.");
        }
        db.sql("""
                        insert into notification_preference(user_id, external, reminders) values (?,?,?)
                        on conflict (user_id) do update set external = excluded.external, reminders = excluded.reminders""")
                .params(CurrentUser.get().userId(), p.external(), p.reminders()).update();
    }
}
