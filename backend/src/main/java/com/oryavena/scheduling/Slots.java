package com.oryavena.scheduling;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/** Open slots are computed from weekly rules, minus leave, past times and existing bookings. */
@Service
public class Slots {
    public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    public static final int DAYS_AHEAD = 30;

    public record Slot(Instant startsAt, Instant endsAt) {
    }

    private record Rule(int day, LocalTime start, LocalTime end, int minutes) {
    }

    private record Range(LocalDate from, LocalDate to) {
    }

    private record Doctor(UUID id, LocalDate validUntil) {
    }

    private final JdbcClient db;

    public Slots(JdbcClient db) {
        this.db = db;
    }

    /**
     * Empty unless the doctor and facility are currently listed and linked, and offer the mode (any if null).
     * Times held for someone on the waiting list are shown only to that patient.
     */
    public List<Slot> open(UUID affiliationId, LocalDate day, String mode, UUID forPatient) {
        LocalDate today = LocalDate.now(ZONE);
        if (day.isBefore(today) || day.isAfter(today.plusDays(DAYS_AHEAD))) {
            return List.of();
        }
        var doctor = db.sql("""
                        select p.id, p.registration_valid_until from affiliation a
                        join listed_practitioner p on p.id = a.practitioner_id join listed_facility f on f.id = a.facility_id
                        where a.id = :a and a.status = 'ACTIVE' and (cast(:mode as text) is null or :mode = any(a.modes))""")
                .param("a", affiliationId).param("mode", mode, java.sql.Types.VARCHAR)
                .query((rs, i) -> new Doctor(rs.getObject(1, UUID.class), rs.getObject(2, LocalDate.class))).optional();
        if (doctor.isEmpty() || (doctor.get().validUntil() != null && day.isAfter(doctor.get().validUntil()))) {
            return List.of();
        }
        boolean onLeave = db.sql("select starts_on, ends_on from schedule_leave where practitioner_id = ? and removed_at is null")
                .param(doctor.get().id())
                .query((rs, i) -> new Range(rs.getObject(1, LocalDate.class), rs.getObject(2, LocalDate.class)))
                .list().stream().anyMatch(r -> !day.isBefore(r.from()) && !day.isAfter(r.to()));
        if (onLeave) {
            return List.of();
        }
        List<Slot> taken = db.sql("""
                        select starts_at, ends_at from appointment where practitioner_id = ? and status <> 'CANCELLED'
                          and not walk_in and ends_at > ? and starts_at < ?""")
                .params(doctor.get().id(), Timestamp.from(day.atStartOfDay(ZONE).toInstant()),
                        Timestamp.from(day.plusDays(1).atStartOfDay(ZONE).toInstant()))
                .query((rs, i) -> new Slot(rs.getTimestamp(1).toInstant(), rs.getTimestamp(2).toInstant())).list();
        taken = new ArrayList<>(taken);
        taken.addAll(db.sql("""
                        select w.offered_starts_at, w.offered_ends_at from waitlist w join affiliation a on a.id = w.affiliation_id
                        where a.practitioner_id = :doctor and w.status = 'OFFERED' and w.offer_expires_at > now()
                          and (cast(:patient as uuid) is null or w.patient_id <> :patient)""")
                .param("doctor", doctor.get().id()).param("patient", forPatient, java.sql.Types.OTHER)
                .query((rs, i) -> new Slot(rs.getTimestamp(1).toInstant(), rs.getTimestamp(2).toInstant())).list());
        List<Slot> busy = taken;
        Instant now = Instant.now();
        TreeMap<Instant, Slot> open = new TreeMap<>();
        for (Rule r : rules(affiliationId, day.getDayOfWeek().getValue())) {
            for (int m = r.start().toSecondOfDay() / 60; m + r.minutes() <= r.end().toSecondOfDay() / 60; m += r.minutes()) {
                Instant start = day.atTime(m / 60, m % 60).atZone(ZONE).toInstant();
                Instant end = start.plusSeconds(r.minutes() * 60L);
                if (start.isAfter(now) && busy.stream().noneMatch(t -> start.isBefore(t.endsAt()) && end.isAfter(t.startsAt()))) {
                    open.put(start, new Slot(start, end));
                }
            }
        }
        return List.copyOf(open.values());
    }

    private List<Rule> rules(UUID affiliationId, int dayOfWeek) {
        return db.sql("""
                        select day_of_week, start_time, end_time, slot_minutes from availability_rule
                        where affiliation_id = ? and day_of_week = ? and removed_at is null""")
                .params(affiliationId, dayOfWeek)
                .query((rs, i) -> new Rule(rs.getInt(1), rs.getObject(2, LocalTime.class), rs.getObject(3, LocalTime.class), rs.getInt(4)))
                .list();
    }
}
