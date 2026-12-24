package com.oryavena.hospital;

import com.oryavena.common.ApiException;
import com.oryavena.notification.Notifications;
import com.oryavena.patient.PatientAccess;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.*;

/** Shared admission reads and writes. Callers authorise first. */
@Component
public class Admissions {
    /** Placeholder; each hospital will want its own. */
    public static final int RESERVATION_HOURS = 4;

    private final JdbcClient db;
    private final Notifications notifications;

    public Admissions(JdbcClient db, Notifications notifications) {
        this.db = db;
        this.notifications = notifications;
    }

    void event(UUID admissionId, UUID actor, String event, String note) {
        db.sql("insert into admission_event(admission_id, actor_id, event, note) values (?,?,?,?)")
                .params(admissionId, actor, event, note).update();
    }

    void tellPatient(UUID patientId, String message) {
        db.sql("""
                        select p.owner_user_id from patient p where p.id = :p and p.owner_user_id is not null
                        union select g.user_id from patient p join patient_guardian g on g.patient_id = p.id
                          where p.id = :p and g.ended_at is null and %s""".formatted(PatientAccess.MINOR))
                .param("p", patientId).query(UUID.class).list()
                .forEach(u -> notifications.send(u, message, "/stays"));
    }

    void tellDoctor(UUID practitionerId, String message) {
        db.sql("select user_id from practitioner where id = ?").param(practitionerId).query(UUID.class).list()
                .forEach(u -> notifications.send(u, message, "/inpatients"));
    }

    @Scheduled(fixedDelay = 60_000)
    public void expireReservations() {
        db.sql("update bed_assignment set to_at = now() where to_at is null and kind = 'RESERVED' and reserved_until < now()").update();
    }

    Optional<Map<String, Object>> currentBed(UUID admissionId) {
        return db.sql("""
                        select b.id "bedId", b.label, w.name "ward", w.category, a.kind, a.reserved_until "reservedUntil"
                        from bed_assignment a join bed b on b.id = a.bed_id join ward w on w.id = b.ward_id
                        where a.admission_id = ? and a.to_at is null and (a.kind = 'OCCUPIED' or a.reserved_until > now())""")
                .param(admissionId).query().listOfRows().stream().findFirst();
    }

    /** Puts the admission in a bed, ending whatever it held before. The unique indexes settle races. */
    void assign(UUID facilityId, UUID admissionId, UUID bedId, boolean reserve) {
        var rate = db.sql("""
                        select w.daily_rate_minor from bed b join ward w on w.id = b.ward_id
                        where b.id = ? and w.facility_id = ? and b.state = 'AVAILABLE' for update of b""")
                .params(bedId, facilityId).query(Long.class).optional()
                .orElseThrow(() -> ApiException.conflict("BED_UNAVAILABLE", "That bed is not ready.", "Choose another bed."));
        expireReservations();
        db.sql("update bed_assignment set to_at = now() where admission_id = ? and to_at is null").param(admissionId).update();
        if (db.sql("""
                        insert into bed_assignment(id, admission_id, bed_id, kind, daily_rate_minor, reserved_until)
                        values (?,?,?,?,?, case when ? then now() + make_interval(hours => ?) end) on conflict do nothing""")
                .params(UUID.randomUUID(), admissionId, bedId, reserve ? "RESERVED" : "OCCUPIED", rate, reserve, RESERVATION_HOURS)
                .update() == 0) {
            throw ApiException.conflict("BED_TAKEN", "Someone else has just taken that bed.", "Choose another bed.");
        }
    }

    /** Bed days (each started 24 hours, at the rate of the bed held when it started), then the ledger. */
    Map<String, Object> bill(UUID admissionId) {
        var lines = db.sql("""
                        with stay as (select admitted_at, greatest(1, ceil(extract(epoch from
                               coalesce(discharged_at, now()) - admitted_at) / 86400))::int days
                             from admission where id = ? and admitted_at is not null)
                        select x.daily_rate_minor "rate", x.ward, count(*) "days" from stay, generate_series(0, stay.days - 1) k
                        cross join lateral (select a.daily_rate_minor, w.name ward from bed_assignment a
                             join bed b on b.id = a.bed_id join ward w on w.id = b.ward_id
                             where a.admission_id = ? and a.kind = 'OCCUPIED' and a.from_at <= stay.admitted_at + k * interval '24 hours'
                             order by a.from_at desc limit 1) x
                        group by x.daily_rate_minor, x.ward order by x.ward""")
                .params(admissionId, admissionId).query().listOfRows();
        var entries = db.sql("""
                        select at, kind, description, amount_minor "amountMinor" from admission_ledger
                        where admission_id = ? order by id""").param(admissionId).query().listOfRows();
        long beds = lines.stream().mapToLong(l -> (long) l.get("rate") * (long) l.get("days")).sum();
        long other = entries.stream().filter(e -> !e.get("kind").equals("DEPOSIT")).mapToLong(e -> (long) e.get("amountMinor")).sum();
        long paid = entries.stream().filter(e -> e.get("kind").equals("DEPOSIT")).mapToLong(e -> (long) e.get("amountMinor")).sum();
        return Map.of("bedDays", lines, "entries", entries, "totalMinor", beds + other, "depositsMinor", paid,
                "balanceMinor", beds + other - paid);
    }

    /** Latest summary version; {@code signedOnly} hides drafts. */
    Optional<Map<String, Object>> summary(UUID admissionId, boolean signedOnly) {
        var found = db.sql("""
                        select s.version, s.signed, s.outcome, s.outcome_note "outcomeNote", s.diagnosis, s.course, s.instructions,
                               s.warning_signs "warningSigns", s.referrals, s.follow_up_on "followUpOn", s.no_medicines "noMedicines",
                               s.pending_owner "pendingOwner", s.pending_due "pendingDue", s.change_reason "changeReason",
                               s.created_at "at", u.display_name "author"
                        from discharge_summary s join app_user u on u.id = s.author_id
                        where s.admission_id = ? and (not ? or s.signed) order by s.version desc limit 1""")
                .params(admissionId, signedOnly).query().listOfRows().stream().findFirst();
        found.ifPresent(s -> s.put("medicines", db.sql("""
                        select action, medicine, directions, reason from discharge_medicine
                        where admission_id = ? and version = ? order by position""")
                .params(admissionId, s.get("version")).query().listOfRows()));
        return found;
    }
}
