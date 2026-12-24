package com.oryavena.diagnostics;

import com.oryavena.common.ApiException;
import com.oryavena.notification.Notifications;
import com.oryavena.patient.PatientAccess;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * A critical value stays open until a person records what they did about it. These are in-app messages only,
 * so a laboratory must not rely on them instead of telephoning.
 */
@Component
public class Alerts {
    public static final int ESCALATE_AFTER_MINUTES = 30;

    private final JdbcClient db;
    private final Notifications notifications;

    public Alerts(JdbcClient db, Notifications notifications) {
        this.db = db;
        this.notifications = notifications;
    }

    void tellPatient(UUID patientId, String message) {
        db.sql("""
                        select p.owner_user_id from patient p where p.id = :p and p.owner_user_id is not null
                        union select g.user_id from patient p join patient_guardian g on g.patient_id = p.id
                          where p.id = :p and g.ended_at is null and %s""".formatted(PatientAccess.MINOR))
                .param("p", patientId).query(UUID.class).list()
                .forEach(u -> notifications.send(u, message, "/tests"));
    }

    void tellStaff(UUID facilityId, String role, String message) {
        db.sql("""
                        select m.user_id from membership m join facility f on f.org_id = m.org_id
                        where f.id = ? and m.status = 'ACTIVE' and m.role = ? and (m.branch_id is null or m.branch_id = f.branch_id)""")
                .params(facilityId, role).query(UUID.class).list()
                .forEach(u -> notifications.send(u, message, "/lab"));
    }

    private void tellReferrer(UUID itemId, String message) {
        db.sql("""
                        select p.user_id from lab_order_item i join lab_order o on o.id = i.order_id
                        join test_request q on q.id = o.request_id join practitioner p on p.id = q.practitioner_id
                        where i.id = ?""").param(itemId).query(UUID.class).list()
                .forEach(u -> notifications.send(u, message, "/results"));
    }

    void raise(UUID itemId, UUID facilityId) {
        db.sql("insert into critical_alert(id, item_id) values (?,?)").params(UUID.randomUUID(), itemId).update();
        tellReferrer(itemId, "CRITICAL result on a test you ordered. Review and acknowledge it now");
        tellStaff(facilityId, "DIAGNOSTIC_SIGNATORY", "Critical result released. Telephone the patient or doctor, then record it");
    }

    public void acknowledge(UUID alertId, UUID actor, String note) {
        if (db.sql("update critical_alert set acknowledged_by = ?, acknowledged_at = now(), note = ? where id = ? and acknowledged_at is null")
                .params(actor, note, alertId).update() == 0) {
            throw ApiException.conflict("ALREADY_DONE", "This alert was already acknowledged.", "Refresh.");
        }
    }

    @Scheduled(fixedDelay = 60_000)
    @Transactional
    public void escalate() {
        db.sql("""
                        update critical_alert a set escalated_at = now() from lab_order_item i join lab_order o on o.id = i.order_id
                        where i.id = a.item_id and a.acknowledged_at is null and a.escalated_at is null
                          and a.created_at < now() - make_interval(mins => ?)
                        returning a.item_id, o.facility_id""")
                .param(ESCALATE_AFTER_MINUTES)
                .query((rs, n) -> Map.entry(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class))).list()
                .forEach(e -> {
                    tellReferrer(e.getKey(), "A critical result is still not acknowledged");
                    tellStaff(e.getValue(), "DIAGNOSTIC_SIGNATORY", "A critical result is still not acknowledged");
                });
    }
}
