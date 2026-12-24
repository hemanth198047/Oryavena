package com.oryavena.clinical;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.patient.PatientAccess;
import com.oryavena.patient.Scope;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/** The patient's side: read signed records and decide which doctor may see the health record, and for how long. */
@RestController
@RequestMapping("/api/v1")
public class PatientClinicalController {
    record Grant(@NotNull UUID doctorId, @Min(1) @Max(365) int days) {
    }
    record Decision(boolean grant, @Min(1) @Max(365) int days) {
    }

    private final JdbcClient db;
    private final PatientAccess access;
    private final Records records;
    private final AuditService audit;

    public PatientClinicalController(JdbcClient db, PatientAccess access, Records records, AuditService audit) {
        this.db = db;
        this.access = access;
        this.records = records;
        this.audit = audit;
    }

    @GetMapping("/patients/{patientId}/visits")
    List<Map<String, Object>> visits(@PathVariable UUID patientId) {
        var who = access.read(patientId, Scope.HEALTH);
        return records.signedVisits(patientId, who.seesConfidential());
    }

    /** Doctors this person has booked with, and what each may currently see. */
    @GetMapping("/patients/{patientId}/consents")
    List<Map<String, Object>> consents(@PathVariable UUID patientId) {
        access.manage(patientId);
        return db.sql("""
                        select p.id "doctorId", p.display_name "doctor", c.id "consentId", c.purpose, c.expires_at "expiresAt",
                               case when c.status = 'GRANTED' and c.expires_at <= now() then null else c.status end "status"
                        from (select distinct practitioner_id from appointment where patient_id = :p and status <> 'CANCELLED') a
                        join practitioner p on p.id = a.practitioner_id
                        left join clinical_consent c on c.patient_id = :p and c.practitioner_id = p.id
                          and c.status in ('REQUESTED','GRANTED')
                        order by p.display_name""").param("p", patientId).query().listOfRows();
    }

    @PostMapping("/patients/{patientId}/consents")
    @Transactional
    void grant(@PathVariable UUID patientId, @Valid @RequestBody Grant g) {
        var who = access.manage(patientId);
        db.sql("update clinical_consent set status = 'REVOKED', decided_at = now() where patient_id = ? and practitioner_id = ? and status in ('REQUESTED','GRANTED')")
                .params(patientId, g.doctorId()).update();
        int n = db.sql("""
                        insert into clinical_consent(id, patient_id, practitioner_id, status, purpose, expires_at, decided_by, decided_at)
                        select ?, ?, p.id, 'GRANTED', 'Shared by the patient', now() + make_interval(days => ?), ?, now()
                        from listed_practitioner p where p.id = ? and exists (select 1 from appointment a
                          where a.patient_id = ? and a.practitioner_id = p.id and a.status <> 'CANCELLED')""")
                .params(UUID.randomUUID(), patientId, g.days(), who.userId(), g.doctorId(), patientId).update();
        if (n == 0) {
            throw ApiException.badRequest("NOT_SHAREABLE", "You can share with a listed doctor you have booked with.");
        }
        audit.success(who.userId(), "CONSENT_GRANTED", "PRACTITIONER", g.doctorId(), who.subjectUserId(), null);
    }

    @PostMapping("/patients/{patientId}/consents/{id}/decision")
    @Transactional
    void decide(@PathVariable UUID patientId, @PathVariable UUID id, @Valid @RequestBody Decision d) {
        var who = access.manage(patientId);
        int n = db.sql("""
                        update clinical_consent set status = ?, expires_at = case when ? then now() + make_interval(days => ?) end,
                          decided_by = ?, decided_at = now()
                        where id = ? and patient_id = ? and status = 'REQUESTED'""")
                .params(d.grant() ? "GRANTED" : "DECLINED", d.grant(), d.days(), who.userId(), id, patientId).update();
        if (n == 0) {
            throw ApiException.conflict("STALE", "This request is no longer waiting.", "Refresh the page.");
        }
        audit.success(who.userId(), d.grant() ? "CONSENT_GRANTED" : "CONSENT_DECLINED", "CONSENT", id, who.subjectUserId(), null);
    }

    /** Takes effect on the doctor's next request. */
    @PostMapping("/patients/{patientId}/consents/{id}/revoke")
    void revoke(@PathVariable UUID patientId, @PathVariable UUID id) {
        var who = access.manage(patientId);
        if (db.sql("update clinical_consent set status = 'REVOKED', decided_at = now() where id = ? and patient_id = ? and status = 'GRANTED'")
                .params(id, patientId).update() == 1) {
            audit.success(who.userId(), "CONSENT_REVOKED", "CONSENT", id, who.subjectUserId(), null);
        }
    }

    /** The person chooses to copy prescribed medicines into their current-medicines list. */
    @PostMapping("/patients/{patientId}/prescriptions/{rxId}/add-medicines")
    @Transactional
    Map<String, Integer> addMedicines(@PathVariable UUID patientId, @PathVariable UUID rxId) {
        var who = access.write(patientId, Scope.HEALTH);
        var rx = db.sql("""
                        select e.confidential from prescription r join encounter e on e.id = r.encounter_id
                        where r.id = ? and r.patient_id = ? and r.status = 'ISSUED'""")
                .params(rxId, patientId).query(Boolean.class).optional()
                .filter(confidential -> !confidential || who.seesConfidential())
                .orElseThrow(() -> ApiException.notFound("Prescription"));
        int added = 0;
        for (var item : records.items(rxId)) {
            String title = item.get("medicine") + (item.get("strength") == null ? "" : " " + item.get("strength"));
            boolean present = db.sql("""
                            select count(*) from health_entry e join health_entry_version v on v.entry_id = e.id
                              and v.version = e.current_version
                            where e.patient_id = ? and e.type = 'MEDICATION' and v.status = 'ACTIVE' and lower(v.title) = lower(?)""")
                    .params(patientId, title).query(Integer.class).single() > 0;
            if (present) {
                continue;
            }
            UUID entry = UUID.randomUUID();
            db.sql("insert into health_entry(id, patient_id, type, confidential) values (?,?,'MEDICATION',?)")
                    .params(entry, patientId, rx).update();
            db.sql("""
                            insert into health_entry_version(entry_id, version, title, details, status, source, author_user_id)
                            values (?,1,?,?,'ACTIVE','PRESCRIPTION',?)""")
                    .params(entry, title, item.get("dose") + ", " + item.get("frequency") + ", " + item.get("duration"),
                            who.userId()).update();
            added++;
        }
        audit.success(who.userId(), "MEDICINES_ADDED", "PRESCRIPTION", rxId, who.subjectUserId(), null);
        return Map.of("added", added);
    }

    /** Public: lets a pharmacist check a printed prescription. No patient details are returned. */
    @GetMapping("/public/prescriptions/{code}")
    Map<String, Object> verify(@PathVariable String code) {
        var row = db.sql("""
                        select r.id, r.status, r.dispense_status "dispenseStatus", r.issued_at "issuedAt", p.display_name "doctor",
                               p.registration_council "council", p.registration_number "registrationNumber", a.mode "consultation"
                        from prescription r join practitioner p on p.id = r.practitioner_id
                        join encounter e on e.id = r.encounter_id join appointment a on a.id = e.appointment_id where r.verification_code = ?""")
                .param(code).query().listOfRows();
        if (row.isEmpty()) {
            throw ApiException.notFound("Prescription");
        }
        Map<String, Object> out = new LinkedHashMap<>(row.getFirst());
        out.put("items", records.items((UUID) out.remove("id")));
        return out;
    }
}
