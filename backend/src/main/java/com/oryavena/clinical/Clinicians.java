package com.oryavena.clinical;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.notification.Notifications;
import com.oryavena.patient.PatientAccess;
import com.oryavena.security.CurrentUser;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * Who may act as a treating clinician: a verified, unexpired registration and two-step sign-in.
 * Nothing here comes from an organization role; administrators never reach clinical content.
 */
@Service
public class Clinicians {
    public record Clinician(UUID userId, UUID practitionerId, String practiceSystem) {
    }

    private final JdbcClient db;
    private final AuditService audit;
    private final Notifications notifications;

    public Clinicians(JdbcClient db, AuditService audit, Notifications notifications) {
        this.db = db;
        this.audit = audit;
        this.notifications = notifications;
    }

    public Clinician require() {
        var me = CurrentUser.get();
        var found = db.sql("""
                        select id, practice_system from practitioner where user_id = ? and status = 'VERIFIED'
                          and (registration_valid_until is null
                               or registration_valid_until >= (now() at time zone 'Asia/Kolkata')::date)""")
                .param(me.userId())
                .query((rs, i) -> new Clinician(me.userId(), rs.getObject(1, UUID.class), rs.getString(2))).optional();
        if (found.isEmpty()) {
            audit.denied(me.userId(), "CLINICAL_ACCESS", "PRACTITIONER", null, null, null);
            throw new ApiException(org.springframework.http.HttpStatus.FORBIDDEN, "NOT_VERIFIED",
                    "Only a clinician with a current, checked registration can do this.", "Check your professional profile.");
        }
        if (!me.mfa()) {
            throw new ApiException(org.springframework.http.HttpStatus.FORBIDDEN, "MFA_REQUIRED",
                    "Clinical records need two-step sign-in.", "Turn it on in Settings, then sign in again.");
        }
        return found.get();
    }

    public boolean hasConsent(UUID patientId, UUID practitionerId) {
        return db.sql("""
                        select count(*) from clinical_consent where patient_id = ? and practitioner_id = ?
                          and status = 'GRANTED' and expires_at > now()""")
                .params(patientId, practitionerId).query(Integer.class).single() > 0;
    }

    /** A clinician may only ask about people who have actually booked with them. */
    public void requireRelationship(Clinician c, UUID patientId) {
        if (db.sql("select count(*) from appointment where patient_id = ? and practitioner_id = ? and status <> 'CANCELLED'")
                .params(patientId, c.practitionerId()).query(Integer.class).single() == 0) {
            audit.denied(c.userId(), "CLINICAL_ACCESS", "PATIENT", patientId, null, null);
            throw ApiException.forbidden();
        }
    }

    public UUID subject(UUID patientId) {
        return db.sql("select coalesce(owner_user_id, created_by) from patient where id = ?").param(patientId)
                .query(UUID.class).single();
    }

    /** Clinical notices go only to the patient and a minor's guardians, and say nothing clinical. */
    public void tell(UUID patientId, String message) {
        db.sql("""
                        select p.owner_user_id from patient p where p.id = :p and p.owner_user_id is not null
                        union select g.user_id from patient p join patient_guardian g on g.patient_id = p.id
                          where p.id = :p and g.ended_at is null and %s""".formatted(PatientAccess.MINOR))
                .param("p", patientId).query(UUID.class).list()
                .forEach(u -> notifications.send(u, message, "/visits"));
    }
}
