package com.oryavena.clinical;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.*;

/** Read models shared by the patient and clinician views. Callers must authorise first. */
@Component
public class Records {
    private final JdbcClient db;

    public Records(JdbcClient db) {
        this.db = db;
    }

    static final String VERSION_COLUMNS = """
            v.version, v.status, v.complaint, v.findings, v.assessment, v.plan, v.advice, v.bp_systolic "bpSystolic",
            v.bp_diastolic "bpDiastolic", v.pulse, v.temperature_c "temperatureC", v.spo2, v.weight_kg "weightKg",
            v.follow_up_on "followUpOn", v.change_reason "changeReason", v.created_at "at" """;

    /** Latest signed version of each visit; drafts are never shown outside their author. */
    public List<Map<String, Object>> signedVisits(UUID patientId, boolean includeConfidential) {
        var visits = db.sql("select e.id, e.confidential, p.display_name \"doctor\", a.starts_at \"visitAt\", a.mode, " + VERSION_COLUMNS
                        + """
                         from encounter e join encounter_version v on v.encounter_id = e.id and v.version = e.signed_version
                        join practitioner p on p.id = e.practitioner_id join appointment a on a.id = e.appointment_id
                        where e.patient_id = ? and (? or not e.confidential) order by a.starts_at desc limit 100""")
                .params(patientId, includeConfidential).query().listOfRows();
        visits.forEach(v -> {
            v.put("prescriptions", prescriptions((UUID) v.get("id")));
            v.put("referrals", referrals((UUID) v.get("id")));
        });
        return visits;
    }

    public List<Map<String, Object>> prescriptions(UUID encounterId) {
        var list = db.sql("""
                        select id, status, verification_code "code", allergy_check "allergyCheck", cancel_reason "cancelReason",
                               issued_at "issuedAt",
                               dispense_status "dispenseStatus" from prescription where encounter_id = ? order by issued_at""")
                .param(encounterId).query().listOfRows();
        list.forEach(p -> p.put("items", items((UUID) p.get("id"))));
        return list;
    }

    public List<Map<String, Object>> items(UUID prescriptionId) {
        return db.sql("""
                        select medicine, strength, dose, frequency, duration, instructions from prescription_item
                        where prescription_id = ? order by position""").param(prescriptionId).query().listOfRows();
    }

    public List<Map<String, Object>> referrals(UUID encounterId) {
        return db.sql("""
                        select r.id, s.name "specialty", r.reason, r.urgency, p.id "doctorId", p.display_name "doctor"
                        from referral r join specialty s on s.code = r.specialty_code
                        left join listed_practitioner p on p.id = r.to_practitioner_id
                        where r.encounter_id = ? order by r.created_at""").param(encounterId).query().listOfRows();
    }
}
