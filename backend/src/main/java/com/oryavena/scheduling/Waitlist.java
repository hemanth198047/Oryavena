package com.oryavena.scheduling;

import com.oryavena.notification.Notifications;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

/** A freed time is held for one waiting person at a time, then passed to the next. */
@Service
public class Waitlist {
    public static final int HOLD_MINUTES = 30;

    private final JdbcClient db;
    private final Notifications notifications;
    private final Slots slots;

    public Waitlist(JdbcClient db, Notifications notifications, Slots slots) {
        this.db = db;
        this.notifications = notifications;
        this.slots = slots;
    }

    @Transactional
    public void offer(UUID affiliationId, Instant start, Instant end) {
        var day = start.atZone(Slots.ZONE).toLocalDate();
        if (slots.open(affiliationId, day, null, null).stream().noneMatch(s -> s.startsAt().equals(start))) {
            return;
        }
        db.sql("""
                        update waitlist set status = 'OFFERED', offered_starts_at = ?, offered_ends_at = ?,
                          offer_expires_at = now() + make_interval(mins => ?)
                        where id = (select id from waitlist where affiliation_id = ? and day = ? and status = 'WAITING'
                                    order by created_at limit 1 for update skip locked)
                        returning created_by""")
                .params(Timestamp.from(start), Timestamp.from(end), HOLD_MINUTES, affiliationId, day)
                .query(UUID.class).optional()
                .ifPresent(user -> notifications.send(user,
                        "A time opened and is held for you for " + HOLD_MINUTES + " minutes", "/appointments"));
    }

    @Scheduled(fixedDelay = 60_000)
    @Transactional
    public void expire() {
        db.sql("""
                        update waitlist set status = 'EXPIRED' where status = 'OFFERED' and offer_expires_at <= now()
                        returning affiliation_id, offered_starts_at, offered_ends_at""")
                .query((rs, i) -> Map.entry(rs.getObject(1, UUID.class),
                        new Slots.Slot(rs.getTimestamp(2).toInstant(), rs.getTimestamp(3).toInstant())))
                .list().forEach(e -> offer(e.getKey(), e.getValue().startsAt(), e.getValue().endsAt()));
        db.sql("update waitlist set status = 'EXPIRED' where status = 'WAITING' and day < (now() at time zone 'Asia/Kolkata')::date")
                .update();
    }
}
