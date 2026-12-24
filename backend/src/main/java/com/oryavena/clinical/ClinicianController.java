package com.oryavena.clinical;

import com.oryavena.audit.AuditService;
import com.oryavena.clinical.Clinicians.Clinician;
import com.oryavena.common.ApiException;
import com.oryavena.pharmacy.Orders;
import com.oryavena.security.Crypto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * The treating doctor's side. The doctor writes and signs; nothing is generated or decided by software.
 * The allergy check is a name match against what the patient shared, not an interaction check.
 */
@RestController
@RequestMapping("/api/v1/clinician")
public class ClinicianController {
    record Purpose(@NotBlank @Size(max = 200) String purpose) {
    }
    record Note(@Min(1) int version, @Size(max = 2000) String complaint, @Size(max = 4000) String findings,
                @Size(max = 2000) String assessment, @Size(max = 4000) String plan, @Size(max = 2000) String advice,
                @Min(40) @Max(300) Integer bpSystolic, @Min(20) @Max(200) Integer bpDiastolic,
                @Min(20) @Max(300) Integer pulse, @DecimalMin("25") @DecimalMax("45") BigDecimal temperatureC,
                @Min(40) @Max(100) Integer spo2, @DecimalMin("0.2") @DecimalMax("500") BigDecimal weightKg,
                LocalDate followUpOn, @Size(max = 500) String changeReason, boolean confidential) {
    }
    record Sign(@Min(1) int version) {
    }
    record Item(@NotBlank @Size(max = 200) String medicine, @Size(max = 60) String strength, @NotBlank @Size(max = 100) String dose,
                @NotBlank @Size(max = 100) String frequency, @NotBlank @Size(max = 100) String duration,
                @Size(max = 300) String instructions) {
    }
    record Prescribe(@NotEmpty @Size(max = 30) List<@Valid Item> items, boolean acknowledgeWarnings,
                     @NotBlank @Size(max = 60) String idempotencyKey) {
    }
    record Cancel(@NotBlank @Size(max = 300) String reason) {
    }
    record Refer(@NotBlank String specialty, UUID doctorId, @NotBlank @Size(max = 1000) String reason,
                 @NotNull @Pattern(regexp = "ROUTINE|SOON|URGENT") String urgency) {
    }

    /** Systems whose registration may issue medicines here. Legal scope per system is not yet verified. */
    private static final Set<String> PRESCRIBERS =
            Set.of("ALLOPATHY", "DENTISTRY", "AYURVEDA", "UNANI", "SIDDHA", "SOWA_RIGPA", "HOMOEOPATHY");

    private final JdbcClient db;
    private final Clinicians clinicians;
    private final Records records;
    private final AuditService audit;

    private final Orders pharmacyOrders;

    public ClinicianController(JdbcClient db, Clinicians clinicians, Records records, AuditService audit, Orders pharmacyOrders) {
        this.pharmacyOrders = pharmacyOrders;
        this.db = db;
        this.clinicians = clinicians;
        this.records = records;
        this.audit = audit;
    }

    @GetMapping("/visits")
    List<Map<String, Object>> visits() {
        Clinician c = clinicians.require();
        return db.sql("""
                        select a.id, a.patient_id "patientId", p.full_name "patient", a.starts_at "startsAt", a.status,
                               f.name "facility", e.id "encounterId", e.signed_version is not null "signed",
                               (select status from clinical_consent k where k.patient_id = a.patient_id
                                  and k.practitioner_id = a.practitioner_id and (k.status = 'REQUESTED'
                                  or (k.status = 'GRANTED' and k.expires_at > now())) limit 1) "consent"
                        from appointment a join patient p on p.id = a.patient_id join facility f on f.id = a.facility_id
                        left join encounter e on e.appointment_id = a.id
                        where a.practitioner_id = ? and a.status <> 'CANCELLED'
                          and a.starts_at between now() - interval '30 days' and now() + interval '7 days'
                        order by a.starts_at desc limit 200""").param(c.practitionerId()).query().listOfRows();
    }

    @PostMapping("/patients/{patientId}/consent-request")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Transactional
    void requestConsent(@PathVariable UUID patientId, @Valid @RequestBody Purpose body) {
        Clinician c = clinicians.require();
        clinicians.requireRelationship(c, patientId);
        if (clinicians.hasConsent(patientId, c.practitionerId())) {
            throw ApiException.conflict("ALREADY_SHARED", "This record is already shared with you.", "Open it.");
        }
        expireOld(patientId, c.practitionerId());
        if (db.sql("insert into clinical_consent(id, patient_id, practitioner_id, status, purpose) values (?,?,?,'REQUESTED',?) on conflict do nothing")
                .params(UUID.randomUUID(), patientId, c.practitionerId(), body.purpose().trim()).update() == 1) {
            clinicians.tell(patientId, "A doctor asked to see your health record");
            audit.success(c.userId(), "CONSENT_REQUESTED", "PATIENT", patientId, clinicians.subject(patientId), null);
        }
    }

    private void expireOld(UUID patientId, UUID practitionerId) {
        db.sql("update clinical_consent set status = 'REVOKED' where patient_id = ? and practitioner_id = ? and status = 'GRANTED' and expires_at <= now()")
                .params(patientId, practitionerId).update();
    }

    /** The shared record: only with a current consent, and never items the patient marked private. */
    @GetMapping("/patients/{patientId}/record")
    Map<String, Object> record(@PathVariable UUID patientId) {
        Clinician c = clinicians.require();
        clinicians.requireRelationship(c, patientId);
        if (!clinicians.hasConsent(patientId, c.practitionerId())) {
            audit.denied(c.userId(), "CLINICAL_RECORD_VIEW", "PATIENT", patientId, clinicians.subject(patientId), null);
            throw new ApiException(HttpStatus.FORBIDDEN, "NO_CONSENT", "The patient has not shared their record with you.",
                    "Ask for access; they decide.");
        }
        audit.success(c.userId(), "CLINICAL_RECORD_VIEWED", "PATIENT", patientId, clinicians.subject(patientId), null);
        Map<String, Object> out = new LinkedHashMap<>(db.sql("""
                        select full_name "name", date_of_birth "dateOfBirth", sex, blood_group "bloodGroup"
                        from patient where id = ?""").param(patientId).query().singleRow());
        out.put("entries", db.sql("""
                        select e.id, e.type, v.title, v.details, v.severity, v.status, v.source, v.event_date "eventDate"
                        from health_entry e join health_entry_version v on v.entry_id = e.id and v.version = e.current_version
                        where e.patient_id = ? and not e.confidential and v.status <> 'ENTERED_IN_ERROR'
                        order by e.type, v.status, v.title""").param(patientId).query().listOfRows());
        out.put("visits", records.signedVisits(patientId, false));
        return out;
    }

    @PostMapping("/appointments/{appointmentId}/encounter")
    @Transactional
    Map<String, UUID> open(@PathVariable UUID appointmentId) {
        Clinician c = clinicians.require();
        var existing = db.sql("select id from encounter where appointment_id = ? and practitioner_id = ?")
                .params(appointmentId, c.practitionerId()).query(UUID.class).optional();
        if (existing.isPresent()) {
            return Map.of("id", existing.get());
        }
        UUID id = UUID.randomUUID();
        int n = db.sql("""
                        insert into encounter(id, appointment_id, patient_id, practitioner_id)
                        select ?, a.id, a.patient_id, a.practitioner_id from appointment a
                        where a.id = ? and a.practitioner_id = ? and a.patient_id is not null
                          and a.status in ('CHECKED_IN','IN_CONSULTATION','COMPLETED') and a.starts_at > now() - interval '7 days'
                        on conflict do nothing""").params(id, appointmentId, c.practitionerId()).update();
        if (n == 0) {
            throw ApiException.conflict("NOT_OPEN", "Notes can be started once the patient has arrived, up to 7 days after.",
                    "Check the patient in first. Walk-ins without an account cannot have notes yet.");
        }
        db.sql("insert into encounter_version(encounter_id, version, status, author_user_id) values (?,1,'DRAFT',?)")
                .params(id, c.userId()).update();
        audit("ENCOUNTER_OPENED", id, c);
        return Map.of("id", id);
    }

    private record Encounter(UUID id, UUID patientId, int version, Integer signed, boolean confidential) {
    }

    /** Only the author. Locks the row so two saves cannot both win. */
    private Encounter own(UUID id, Clinician c) {
        return db.sql("""
                        select id, patient_id, current_version, signed_version, confidential from encounter
                        where id = ? and practitioner_id = ? for update""")
                .params(id, c.practitionerId())
                .query((rs, i) -> new Encounter(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getInt(3),
                        rs.getObject(4, Integer.class), rs.getBoolean(5)))
                .optional().orElseThrow(() -> {
                    audit.denied(c.userId(), "ENCOUNTER_ACCESS", "ENCOUNTER", id, null, null);
                    return ApiException.forbidden();
                });
    }

    private void audit(String action, UUID encounterId, Clinician c) {
        UUID patient = db.sql("select patient_id from encounter where id = ?").param(encounterId).query(UUID.class).single();
        audit.success(c.userId(), action, "ENCOUNTER", encounterId, clinicians.subject(patient), null);
    }

    @GetMapping("/encounters/{id}")
    @Transactional
    Map<String, Object> encounter(@PathVariable UUID id) {
        Clinician c = clinicians.require();
        Encounter e = own(id, c);
        Map<String, Object> out = new LinkedHashMap<>(db.sql("""
                        select e.id, e.patient_id "patientId", pt.full_name "patient", a.starts_at "visitAt", a.reason, a.mode,
                               e.confidential, e.signed_version "signedVersion"
                        from encounter e join patient pt on pt.id = e.patient_id join appointment a on a.id = e.appointment_id
                        where e.id = ?""").param(id).query().singleRow());
        out.put("versions", db.sql("select " + Records.VERSION_COLUMNS
                        + "from encounter_version v where v.encounter_id = ? order by v.version desc").param(id).query().listOfRows());
        out.put("prescriptions", records.prescriptions(id));
        out.put("referrals", records.referrals(id));
        out.put("canPrescribe", PRESCRIBERS.contains(c.practiceSystem()));
        audit("ENCOUNTER_VIEWED", e.id(), c);
        return out;
    }

    /** Every save is a new version. Changing a signed note needs a reason and a new signature. */
    @PutMapping("/encounters/{id}")
    @Transactional
    void save(@PathVariable UUID id, @Valid @RequestBody Note n) {
        Clinician c = clinicians.require();
        Encounter e = own(id, c);
        requireCurrent(e, n.version());
        if (e.signed() != null && (n.changeReason() == null || n.changeReason().isBlank())) {
            throw ApiException.badRequest("REASON_REQUIRED", "Say why you are amending a signed note.");
        }
        if (n.followUpOn() != null && e.signed() == null && n.followUpOn().isBefore(LocalDate.now())) {
            throw ApiException.badRequest("FOLLOW_UP", "The follow-up date is in the past.");
        }
        db.sql("""
                        insert into encounter_version(encounter_id, version, status, complaint, findings, assessment, plan, advice,
                          bp_systolic, bp_diastolic, pulse, temperature_c, spo2, weight_kg, follow_up_on, change_reason, author_user_id)
                        values (?,?,'DRAFT',?,?,?,?,?,?,?,?,?,?,?,?,?,?)""")
                .params(id, e.version() + 1, n.complaint(), n.findings(), n.assessment(), n.plan(), n.advice(), n.bpSystolic(),
                        n.bpDiastolic(), n.pulse(), n.temperatureC(), n.spo2(), n.weightKg(), n.followUpOn(), n.changeReason(),
                        c.userId())
                .update();
        // Privacy covers the whole visit, signed version included, from this save onwards.
        db.sql("update encounter set current_version = ?, confidential = ? where id = ?")
                .params(e.version() + 1, n.confidential(), id).update();
        audit("ENCOUNTER_SAVED", id, c);
    }

    private void requireCurrent(Encounter e, int version) {
        if (e.version() != version) {
            throw ApiException.conflict("STALE", "This note changed since you opened it.", "Reload before saving.");
        }
    }

    @PostMapping("/encounters/{id}/sign")
    @Transactional
    void sign(@PathVariable UUID id, @Valid @RequestBody Sign body) {
        Clinician c = clinicians.require();
        Encounter e = own(id, c);
        requireCurrent(e, body.version());
        int n = db.sql("""
                        insert into encounter_version(encounter_id, version, status, complaint, findings, assessment, plan, advice,
                          bp_systolic, bp_diastolic, pulse, temperature_c, spo2, weight_kg, follow_up_on, change_reason, author_user_id)
                        select encounter_id, ?, 'SIGNED', complaint, findings, assessment, plan, advice, bp_systolic, bp_diastolic,
                          pulse, temperature_c, spo2, weight_kg, follow_up_on, change_reason, ?
                        from encounter_version where encounter_id = ? and version = ? and status = 'DRAFT'
                          and coalesce(complaint, findings, assessment, plan, advice) is not null""")
                .params(e.version() + 1, c.userId(), id, e.version()).update();
        if (n == 0) {
            throw ApiException.conflict("NOTHING_TO_SIGN", "There is no unsigned note with text to sign.", "Save the note first.");
        }
        db.sql("update encounter set current_version = ?, signed_version = ? where id = ?")
                .params(e.version() + 1, e.version() + 1, id).update();
        clinicians.tell(e.patientId(), e.signed() == null ? "A visit record is ready" : "A visit record was corrected");
        audit("ENCOUNTER_SIGNED", id, c);
    }

    /**
     * Issued prescriptions cannot be edited; cancel and issue again. Without consent no allergy check can run,
     * and the doctor must say they know that.
     */
    @PostMapping("/encounters/{id}/prescriptions")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, UUID> prescribe(@PathVariable UUID id, @Valid @RequestBody Prescribe body) {
        Clinician c = clinicians.require();
        Encounter e = own(id, c);
        if (!PRESCRIBERS.contains(c.practiceSystem())) {
            throw ApiException.forbidden();
        }
        if (e.signed() == null) {
            throw ApiException.conflict("SIGN_FIRST", "Sign the visit note before prescribing.", "Sign, then issue.");
        }
        var repeat = db.sql("select id from prescription where encounter_id = ? and idempotency_key = ?")
                .params(id, body.idempotencyKey()).query(UUID.class).optional();
        if (repeat.isPresent()) {
            return Map.of("id", repeat.get());
        }
        String check = allergyCheck(e.patientId(), c, body);
        UUID rx = UUID.randomUUID();
        db.sql("""
                        insert into prescription(id, encounter_id, patient_id, practitioner_id, verification_code, allergy_check,
                          idempotency_key) values (?,?,?,?,?,?,?)""")
                .params(rx, id, e.patientId(), c.practitionerId(), Crypto.randomToken(), check, body.idempotencyKey()).update();
        int position = 0;
        for (Item i : body.items()) {
            db.sql("""
                            insert into prescription_item(prescription_id, position, medicine, strength, dose, frequency,
                              duration, instructions) values (?,?,?,?,?,?,?,?)""")
                    .params(rx, position++, i.medicine().trim(), i.strength(), i.dose(), i.frequency(), i.duration(),
                            i.instructions()).update();
        }
        clinicians.tell(e.patientId(), "A prescription was issued");
        audit("PRESCRIPTION_ISSUED", id, c);
        return Map.of("id", rx);
    }

    private String allergyCheck(UUID patientId, Clinician c, Prescribe body) {
        if (!clinicians.hasConsent(patientId, c.practitionerId())) {
            if (!body.acknowledgeWarnings()) {
                throw ApiException.conflict("NO_ALLERGY_CHECK",
                        "No allergy check is possible: the patient has not shared their record.",
                        "Ask them about allergies, then confirm and issue again.");
            }
            return "NOT_PERFORMED";
        }
        List<String> allergies = db.sql("""
                        select v.title from health_entry e
                        join health_entry_version v on v.entry_id = e.id and v.version = e.current_version
                        where e.patient_id = ? and not e.confidential and v.status = 'ACTIVE'
                          and e.type in ('ALLERGY','ADVERSE_REACTION')""").param(patientId).query(String.class).list();
        List<String> matches = allergies.stream().filter(a -> a.strip().length() >= 3 && body.items().stream().anyMatch(i -> {
            String m = i.medicine().toLowerCase(Locale.ROOT).strip();
            String known = a.toLowerCase(Locale.ROOT).strip();
            return m.contains(known) || (m.length() >= 3 && known.contains(m));
        })).toList();
        if (matches.isEmpty()) {
            return "NO_NAME_MATCH";
        }
        if (!body.acknowledgeWarnings()) {
            throw ApiException.conflict("ALLERGY_MATCH", "Recorded allergy or reaction: " + String.join(", ", matches) + ".",
                    "Change the medicine, or confirm you have considered it.");
        }
        return "OVERRIDDEN";
    }

    @PostMapping("/prescriptions/{rxId}/cancel")
    @Transactional
    void cancel(@PathVariable UUID rxId, @Valid @RequestBody Cancel body) {
        Clinician c = clinicians.require();
        var row = db.sql("""
                        update prescription set status = 'CANCELLED', cancel_reason = ?
                        where id = ? and practitioner_id = ? and status = 'ISSUED' returning encounter_id, patient_id""")
                .params(body.reason(), rxId, c.practitionerId()).query().listOfRows();
        if (row.isEmpty()) {
            throw ApiException.conflict("NOT_CANCELLABLE", "This prescription cannot be cancelled.", "Reload the visit.");
        }
        pharmacyOrders.prescriptionCancelled(rxId);
        clinicians.tell((UUID) row.getFirst().get("patient_id"), "A prescription was cancelled. Do not use it; contact your doctor");
        audit("PRESCRIPTION_CANCELLED", (UUID) row.getFirst().get("encounter_id"), c);
    }

    @PostMapping("/encounters/{id}/referrals")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void refer(@PathVariable UUID id, @Valid @RequestBody Refer r) {
        Clinician c = clinicians.require();
        Encounter e = own(id, c);
        int n = db.sql("""
                        insert into referral(id, encounter_id, patient_id, specialty_code, to_practitioner_id, reason, urgency)
                        select :id, :encounter, :patient, s.code, :doctor, :reason, :urgency from specialty s
                        where s.code = :specialty and (cast(:doctor as uuid) is null
                              or exists (select 1 from listed_practitioner p where p.id = :doctor))""")
                .param("id", UUID.randomUUID()).param("encounter", id).param("patient", e.patientId())
                .param("doctor", r.doctorId(), java.sql.Types.OTHER).param("reason", r.reason()).param("urgency", r.urgency())
                .param("specialty", r.specialty()).update();
        if (n == 0) {
            throw ApiException.badRequest("REFERRAL", "Choose a specialty and, if named, a listed doctor.");
        }
        clinicians.tell(e.patientId(), "A referral was added to your visit record");
        audit("REFERRAL_CREATED", id, c);
    }
}
