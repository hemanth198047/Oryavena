package com.oryavena.scheduling;

import com.oryavena.audit.AuditService;
import com.oryavena.notification.Notifications;
import com.oryavena.patient.PatientAccess;
import com.oryavena.payment.Payments;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.format.DateTimeFormatter;
import java.util.*;

/** Shared appointment state changes, their history, and who gets told. */
@Service
public class Appointments {
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH);

    private final JdbcClient db;
    private final Notifications notifications;
    private final AuditService audit;

    private final Payments payments;
    private final Waitlist waitlist;

    public Appointments(JdbcClient db, Notifications notifications, AuditService audit, Payments payments, Waitlist waitlist) {
        this.payments = payments;
        this.waitlist = waitlist;
        this.db = db;
        this.notifications = notifications;
        this.audit = audit;
    }

    public void event(UUID appointmentId, UUID actor, String event) {
        db.sql("insert into appointment_event(appointment_id, actor_id, event) values (?,?,?)")
                .params(appointmentId, actor, event).update();
        UUID subject = db.sql("""
                        select coalesce(p.owner_user_id, p.created_by) from appointment a join patient p on p.id = a.patient_id
                        where a.id = ?""").param(appointmentId).query(UUID.class).optional().orElse(null);
        audit.success(actor, "APPOINTMENT_" + event, "APPOINTMENT", appointmentId, subject, null);
    }

    /** The patient, a minor's guardians, and a caregiver who booked and still has appointment access. */
    public void tellPatient(UUID appointmentId, String what) {
        patientUsers(appointmentId).forEach(user -> notifications.send(user, about(appointmentId, what), "/appointments"));
    }

    public void remind(UUID appointmentId, String what) {
        patientUsers(appointmentId).forEach(user -> notifications.remind(user, about(appointmentId, what), "/appointments"));
    }

    private String about(UUID appointmentId, String what) {
        return db.sql("""
                        select p.display_name, a.starts_at from appointment a join practitioner p on p.id = a.practitioner_id
                        where a.id = ?""").param(appointmentId)
                .query((rs, i) -> what + ": " + rs.getString(1) + ", "
                        + WHEN.format(rs.getTimestamp(2).toInstant().atZone(Slots.ZONE))).single();
    }

    private List<UUID> patientUsers(UUID appointmentId) {
        return db.sql("""
                        select p.owner_user_id from appointment a join patient p on p.id = a.patient_id
                        where a.id = :a and p.owner_user_id is not null
                        union select g.user_id from appointment a join patient p on p.id = a.patient_id
                          join patient_guardian g on g.patient_id = p.id
                          where a.id = :a and g.ended_at is null and %1$s
                        union select d.grantee_user_id from appointment a join delegation d
                          on d.patient_id = a.patient_id and d.grantee_user_id = a.booked_by
                          where a.id = :a and d.revoked_at is null and d.accepted_at is not null and d.expires_at > now()
                            and 'APPOINTMENTS' = any(d.scopes)""".formatted(PatientAccess.MINOR))
                .param("a", appointmentId).query(UUID.class).list();
    }

    /** Cancels a booked or checked-in appointment; returns false if it was not in a cancellable state. */
    @Transactional
    public boolean cancel(UUID appointmentId, UUID actor, String by, String reason) {
        int n = db.sql("""
                        update appointment set status = 'CANCELLED', cancelled_by = ?, cancel_reason = ?
                        where id = ? and status in ('BOOKED','CHECKED_IN')
                          and not exists (select 1 from encounter e where e.appointment_id = appointment.id)""")
                .params(by, reason, appointmentId).update();
        if (n == 0) {
            return false;
        }
        payments.onCancelled(appointmentId, by.equals("PROVIDER"));
        event(appointmentId, actor, "CANCELLED");
        if (by.equals("PROVIDER")) {
            tellPatient(appointmentId, "Cancelled by the provider. Please book another time");
        } else {
            db.sql("""
                            select p.user_id, a.starts_at from appointment a join practitioner p on p.id = a.practitioner_id
                            where a.id = ?""").param(appointmentId)
                    .query((rs, i) -> Map.entry(rs.getObject(1, UUID.class), WHEN.format(rs.getTimestamp(2).toInstant().atZone(Slots.ZONE))))
                    .list().forEach(e -> notifications.send(e.getKey(), "A patient cancelled: " + e.getValue(), "/desk"));
            db.sql("select affiliation_id, starts_at, ends_at from appointment where id = ? and not walk_in and starts_at > now()")
                    .param(appointmentId)
                    .query((rs, i) -> Map.entry(rs.getObject(1, UUID.class),
                            new Slots.Slot(rs.getTimestamp(2).toInstant(), rs.getTimestamp(3).toInstant())))
                    .list().forEach(s -> waitlist.offer(s.getKey(), s.getValue().startsAt(), s.getValue().endsAt()));
        }
        return true;
    }

    /**
     * Used when a doctor or facility can no longer see patients. {@code condition} is a fixed SQL fragment over
     * appointment {@code a}, affiliation {@code af} and facility {@code f}; only the id is data.
     */
    @Transactional
    public void cancelUpcoming(String condition, UUID id, UUID actor, String reason) {
        db.sql("""
                        select a.id from appointment a join affiliation af on af.id = a.affiliation_id
                        join facility f on f.id = a.facility_id
                        where a.status in ('BOOKED','CHECKED_IN') and a.ends_at > now() and """ + " " + condition)
                .param(id).query(UUID.class).list()
                .forEach(a -> cancel(a, actor, "PROVIDER", reason));
    }
}
