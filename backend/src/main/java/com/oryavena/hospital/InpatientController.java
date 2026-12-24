package com.oryavena.hospital;

import com.oryavena.audit.AuditService;
import com.oryavena.clinical.Clinicians;
import com.oryavena.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.sql.Date;
import java.time.LocalDate;
import java.util.*;

/** The attending doctor: asking for admission, and the discharge summary. Only they write it. */
@RestController
@RequestMapping("/api/v1/clinician")
public class InpatientController {
    record Request(@NotNull UUID facilityId, @NotNull @Pattern(regexp = "ROUTINE|URGENT|EMERGENCY") String priority,
                   @NotNull @Pattern(regexp = HospitalController.CATEGORY) String category, @Min(1) @Max(365) int expectedDays,
                   @NotBlank @Size(max = 1000) String reason) {
    }
    record Medicine(@NotNull @Pattern(regexp = "START|CONTINUE|CHANGE|STOP") String action,
                    @NotBlank @Size(max = 200) String medicine, @Size(max = 300) String directions, @Size(max = 300) String reason) {
    }
    record Summary(@NotNull @Pattern(regexp = "ROUTINE|AGAINST_ADVICE|TRANSFER|DIED") String outcome,
                   @Size(max = 1000) String outcomeNote, @Size(max = 2000) String diagnosis, @Size(max = 8000) String course,
                   @Size(max = 4000) String instructions, @Size(max = 2000) String warningSigns, @Size(max = 2000) String referrals,
                   LocalDate followUpOn, Boolean noMedicines, @Size(max = 60) List<@Valid Medicine> medicines,
                   @Size(max = 200) String pendingOwner, LocalDate pendingDue, Boolean confidential,
                   @Size(max = 500) String changeReason, Boolean sign) {
    }

    private final JdbcClient db;
    private final Clinicians clinicians;
    private final Admissions admissions;
    private final AuditService audit;

    public InpatientController(JdbcClient db, Clinicians clinicians, Admissions admissions, AuditService audit) {
        this.db = db;
        this.clinicians = clinicians;
        this.admissions = admissions;
        this.audit = audit;
    }

    @GetMapping("/hospitals")
    List<Map<String, Object>> hospitals() {
        var c = clinicians.require();
        return db.sql("""
                        select f.id, f.name, f.city from affiliation a join listed_facility f on f.id = a.facility_id
                        where a.practitioner_id = ? and a.status = 'ACTIVE' and f.type = 'HOSPITAL' order by f.name""")
                .param(c.practitionerId()).query().listOfRows();
    }

    @PostMapping("/encounters/{encounterId}/admission-request")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void request(@PathVariable UUID encounterId, @Valid @RequestBody Request body) {
        var c = clinicians.require();
        UUID patient = db.sql("select patient_id from encounter where id = ? and practitioner_id = ?")
                .params(encounterId, c.practitionerId()).query(UUID.class).optional().orElseThrow(ApiException::forbidden);
        if (hospitals().stream().noneMatch(h -> h.get("id").equals(body.facilityId()))) {
            throw ApiException.forbidden();
        }
        boolean confidential = db.sql("select confidential from encounter where id = ?").param(encounterId).query(Boolean.class).single();
        UUID id = UUID.randomUUID();
        if (db.sql("""
                        insert into admission(id, facility_id, patient_id, attending_id, priority, category, expected_days, reason,
                          confidential, created_by) values (?,?,?,?,?,?,?,?,?,?) on conflict do nothing""")
                .params(id, body.facilityId(), patient, c.practitionerId(), body.priority(), body.category(), body.expectedDays(),
                        body.reason().trim(), confidential, c.userId()).update() == 0) {
            throw ApiException.conflict("ALREADY_OPEN", "This patient already has an open admission there.", "Use that one.");
        }
        db.sql("""
                        insert into hospital_patient(facility_id, patient_id, local_no, registered_by)
                        values (?, ?, 'UH' || lpad(nextval('hospital_patient_no')::text, 7, '0'), ?) on conflict do nothing""")
                .params(body.facilityId(), patient, c.userId()).update();
        admissions.event(id, c.userId(), "REQUESTED", null);
        admissions.tellPatient(patient, "Your doctor asked for a hospital admission");
        audit.success(c.userId(), "ADMISSION_REQUESTED", "ADMISSION", id, clinicians.subject(patient), null);
    }

    @GetMapping("/admissions")
    List<Map<String, Object>> mine() {
        var c = clinicians.require();
        var list = db.sql("""
                        select x.id, x.status, x.priority, x.reason, x.confidential, x.admitted_at "admittedAt", p.full_name "patient",
                               p.id "patientId", p.date_of_birth "dateOfBirth", f.name "facility"
                        from admission x join patient p on p.id = x.patient_id join facility f on f.id = x.facility_id
                        where x.attending_id = ? and x.status in ('REQUESTED','APPROVED','ADMITTED','DISCHARGED')
                        order by (x.status = 'DISCHARGED'), x.created_at desc limit 100""")
                .param(c.practitionerId()).query().listOfRows();
        list.forEach(a -> {
            UUID id = (UUID) a.get("id");
            admissions.currentBed(id).ifPresent(b -> a.put("bed", b));
            admissions.summary(id, false).ifPresent(s -> a.put("summary", s));
            // Only tests this doctor asked for, unless the patient shares their record with them.
            a.put("pendingTests", db.sql("""
                            select t.name from lab_order o join lab_order_item i on i.order_id = o.id
                            join lab_test t on t.id = i.test_id left join test_request q on q.id = o.request_id
                            where o.patient_id = ? and o.status not in ('COMPLETED','REJECTED','CANCELLED')
                              and (q.practitioner_id = ? or ?)""")
                    .params(a.get("patientId"), c.practitionerId(), clinicians.hasConsent((UUID) a.get("patientId"), c.practitionerId()))
                    .query(String.class).list());
            audit.success(c.userId(), "INPATIENT_VIEWED", "ADMISSION", id, clinicians.subject((UUID) a.get("patientId")), null);
        });
        return list;
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    /** Every save is a new version. Signing checks that the patient would leave with what they need. */
    @PostMapping("/admissions/{id}/summary")
    @Transactional
    void save(@PathVariable UUID id, @Valid @RequestBody Summary s) {
        var c = clinicians.require();
        var a = db.sql("select status from admission where id = ? and attending_id = ? and status in ('ADMITTED','DISCHARGED') for update")
                .params(id, c.practitionerId()).query(String.class).optional().orElseThrow(ApiException::forbidden);
        boolean sign = Boolean.TRUE.equals(s.sign()), discharged = a.equals("DISCHARGED");
        if (discharged && (!sign || blank(s.changeReason()))) {
            throw ApiException.badRequest("AMENDMENT", "After discharge, a change needs a reason and your signature.");
        }
        List<Medicine> medicines = s.medicines() == null ? List.of() : s.medicines();
        boolean none = Boolean.TRUE.equals(s.noMedicines());
        if (sign) {
            List<String> missing = new ArrayList<>();
            if (blank(s.diagnosis())) missing.add("diagnosis");
            if (blank(s.course())) missing.add("hospital course");
            if (!s.outcome().equals("DIED")) {
                if (medicines.isEmpty() && !none) missing.add("medicines (or confirm there are none)");
                if (blank(s.instructions())) missing.add("instructions");
                if (blank(s.warningSigns())) missing.add("warning signs");
                boolean pending = mine().stream().filter(x -> x.get("id").equals(id))
                        .anyMatch(x -> !((List<?>) x.get("pendingTests")).isEmpty());
                if (pending && (blank(s.pendingOwner()) || s.pendingDue() == null)) {
                    missing.add("who follows up the pending results, and by when");
                }
            }
            if ((s.outcome().equals("AGAINST_ADVICE") || s.outcome().equals("TRANSFER")) && blank(s.outcomeNote())) {
                missing.add(s.outcome().equals("TRANSFER") ? "where the patient is going" : "the risks explained to the patient");
            }
            if (!missing.isEmpty()) {
                throw ApiException.badRequest("INCOMPLETE", "Before signing, add: " + String.join(", ", missing) + ".");
            }
        }
        if (none && !medicines.isEmpty()) {
            throw ApiException.badRequest("MEDICINES", "Remove the medicines, or untick \"no medicines\".");
        }
        int version = 1 + db.sql("select coalesce(max(version), 0) from discharge_summary where admission_id = ?").param(id)
                .query(Integer.class).single();
        db.sql("""
                        insert into discharge_summary(admission_id, version, signed, outcome, outcome_note, diagnosis, course, instructions,
                          warning_signs, referrals, follow_up_on, no_medicines, pending_owner, pending_due, change_reason, author_id)
                        values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""")
                .params(id, version, sign, s.outcome(), s.outcomeNote(), s.diagnosis(), s.course(), s.instructions(), s.warningSigns(),
                        s.referrals(), s.followUpOn() == null ? null : Date.valueOf(s.followUpOn()), none, s.pendingOwner(),
                        s.pendingDue() == null ? null : Date.valueOf(s.pendingDue()), discharged ? s.changeReason() : null, c.userId())
                .update();
        for (int i = 0; i < medicines.size(); i++) {
            Medicine m = medicines.get(i);
            db.sql("insert into discharge_medicine(admission_id, version, position, action, medicine, directions, reason) values (?,?,?,?,?,?,?)")
                    .params(id, version, i, m.action(), m.medicine().trim(), m.directions(), m.reason()).update();
        }
        if (Boolean.TRUE.equals(s.confidential())) {
            db.sql("update admission set confidential = true where id = ?").param(id).update();
        }
        admissions.event(id, c.userId(), sign ? "SUMMARY_SIGNED" : "SUMMARY_SAVED", null);
        audit.success(c.userId(), sign ? "DISCHARGE_SUMMARY_SIGNED" : "DISCHARGE_SUMMARY_SAVED", "ADMISSION", id, null, null);
    }
}
