package com.oryavena.hospital;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.patient.PatientAccess;
import com.oryavena.patient.Scope;
import com.oryavena.security.Crypto;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/** The patient's side: registration code, their stays, the approved summary and the bill. */
@RestController
@RequestMapping("/api/v1/patients/{patientId}")
public class StayController {
    private final JdbcClient db;
    private final PatientAccess access;
    private final Admissions admissions;
    private final Crypto crypto;
    private final AuditService audit;

    public StayController(JdbcClient db, PatientAccess access, Admissions admissions, Crypto crypto, AuditService audit) {
        this.db = db;
        this.access = access;
        this.admissions = admissions;
        this.crypto = crypto;
        this.audit = audit;
    }

    @PostMapping("/registration-code")
    @Transactional
    Map<String, Object> code(@PathVariable UUID patientId) {
        var who = access.write(patientId, Scope.PROFILE);
        String code = crypto.randomToken().replaceAll("[^A-Za-z0-9]", "").substring(0, 8).toUpperCase(Locale.ROOT);
        db.sql("insert into registration_code(code_hash, patient_id, created_by, expires_at) values (?,?,?, now() + interval '15 minutes')")
                .params(Crypto.sha256(code), patientId, who.userId()).update();
        return Map.of("code", code, "minutes", 15);
    }

    @GetMapping("/admissions")
    List<Map<String, Object>> stays(@PathVariable UUID patientId) {
        var who = access.read(patientId, Scope.HEALTH);
        var list = db.sql("""
                        select x.id, x.status, x.status_reason "reason", x.category, x.estimate_minor "estimateMinor",
                               x.estimate_note "estimateNote", x.admitted_at "admittedAt", x.discharged_at "dischargedAt",
                               x.created_at "createdAt", f.name "facility", f.phone, d.display_name "doctor", h.local_no "localNo"
                        from admission x join facility f on f.id = x.facility_id join practitioner d on d.id = x.attending_id
                        left join hospital_patient h on h.patient_id = x.patient_id and h.facility_id = x.facility_id
                        where x.patient_id = ? and (? or not x.confidential) order by x.created_at desc limit 50""")
                .params(patientId, who.seesConfidential()).query().listOfRows();
        list.forEach(a -> {
            UUID id = (UUID) a.get("id");
            admissions.currentBed(id).ifPresent(b -> a.put("bed", b));
            if (a.get("status").equals("DISCHARGED")) {
                admissions.summary(id, true).ifPresent(s -> a.put("summary", s));
            }
            if (a.get("admittedAt") != null) {
                a.put("bill", admissions.bill(id));
            }
        });
        audit.success(who.userId(), "STAYS_VIEWED", "PATIENT", patientId, who.subjectUserId(), null);
        return list;
    }

    @PostMapping("/admissions/{id}/cancel")
    @Transactional
    void cancel(@PathVariable UUID patientId, @PathVariable UUID id) {
        var who = access.write(patientId, Scope.HEALTH);
        if (db.sql("""
                        update admission set status = 'CANCELLED' where id = ? and patient_id = ? and status in ('REQUESTED','APPROVED')
                          and (? or not confidential)""").params(id, patientId, who.seesConfidential()).update() == 0) {
            throw ApiException.conflict("NOT_CANCELLABLE", "This admission cannot be cancelled here.", "Speak to the hospital.");
        }
        db.sql("update bed_assignment set to_at = now() where admission_id = ? and to_at is null").param(id).update();
        admissions.event(id, who.userId(), "CANCELLED", null);
    }
}
