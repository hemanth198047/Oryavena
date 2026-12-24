package com.oryavena.patient;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/** Dashboard and timeline. Each section appears only if the caller holds its scope. */
@RestController
@RequestMapping("/api/v1/patients/{patientId}")
public class SummaryController {
    private final JdbcClient db;
    private final PatientAccess access;

    public SummaryController(JdbcClient db, PatientAccess access) {
        this.db = db;
        this.access = access;
    }

    private PatientAccess.Access allowed(UUID patientId, Scope scope) {
        return access.readIfAllowed(patientId, scope).orElse(null);
    }

    @GetMapping("/timeline")
    List<Map<String, Object>> timeline(@PathVariable UUID patientId) {
        var health = allowed(patientId, Scope.HEALTH);
        var docs = allowed(patientId, Scope.DOCUMENTS);
        var visits = allowed(patientId, Scope.APPOINTMENTS);
        if (health == null && docs == null && visits == null) {
            access.read(patientId, Scope.HEALTH); // records the denial and refuses
        }
        boolean confidential = (health != null ? health : docs != null ? docs : visits).seesConfidential();
        return db.sql("""
                        select * from (
                          select e.id, e.type kind, v.title, coalesce(v.event_date, v.created_at::date) "date", v.status, v.source
                          from health_entry e join health_entry_version v on v.entry_id = e.id and v.version = e.current_version
                          where :health and e.patient_id = :p and (:conf or not e.confidential) and v.status <> 'ENTERED_IN_ERROR'
                          union all
                          select id, 'DOCUMENT', title, coalesce(document_date, created_at::date), category, 'UPLOADED'
                          from document where :docs and patient_id = :p and removed_at is null and (:conf or not confidential)
                          union all
                          select a.id, 'APPOINTMENT', 'Appointment with ' || p.display_name,
                                 (a.starts_at at time zone 'Asia/Kolkata')::date, a.status, 'BOOKING'
                          from appointment a join practitioner p on p.id = a.practitioner_id where :appts and a.patient_id = :p
                          union all
                          select e.id, 'VISIT_RECORD', 'Visit record from ' || p.display_name,
                                 (a.starts_at at time zone 'Asia/Kolkata')::date, 'SIGNED', 'CLINICIAN'
                          from encounter e join practitioner p on p.id = e.practitioner_id join appointment a on a.id = e.appointment_id
                          where :health and e.patient_id = :p and e.signed_version is not null and (:conf or not e.confidential)
                          union all
                          select r.id, 'PRESCRIPTION', 'Prescription from ' || p.display_name,
                                 (r.issued_at at time zone 'Asia/Kolkata')::date, r.status, 'CLINICIAN'
                          from prescription r join practitioner p on p.id = r.practitioner_id join encounter e on e.id = r.encounter_id
                          where :health and r.patient_id = :p and (:conf or not e.confidential)
                          union all
                          select o.id, 'TEST_REPORT', t.name || ' at ' || f.name,
                                 (r.created_at at time zone 'Asia/Kolkata')::date, 'RELEASED', 'LABORATORY'
                          from lab_order o join facility f on f.id = o.facility_id join lab_order_item i on i.order_id = o.id
                          join lab_test t on t.id = i.test_id join lab_report r on r.item_id = i.id and r.version =
                               (select max(version) from lab_report x where x.item_id = i.id and x.status = 'RELEASED')
                          left join test_request q on q.id = o.request_id left join encounter e on e.id = q.encounter_id
                          where :health and o.patient_id = :p and (:conf or e.confidential is not true)
                          union all
                          select x.id, 'HOSPITAL_STAY', 'Discharged from ' || f.name,
                                 (x.discharged_at at time zone 'Asia/Kolkata')::date, x.status, 'HOSPITAL'
                          from admission x join facility f on f.id = x.facility_id
                          where :health and x.patient_id = :p and x.status = 'DISCHARGED' and (:conf or not x.confidential)
                        ) t order by "date" desc limit 200""")
                .param("health", health != null).param("docs", docs != null).param("p", patientId)
                .param("conf", confidential).param("appts", visits != null).query().listOfRows();
    }

    /** Only states what is recorded; a missing record is never read as a clinical fact. */
    @GetMapping("/dashboard")
    Map<String, Object> dashboard(@PathVariable UUID patientId) {
        var profile = allowed(patientId, Scope.PROFILE);
        var health = allowed(patientId, Scope.HEALTH);
        var emergency = allowed(patientId, Scope.EMERGENCY);
        var insurance = allowed(patientId, Scope.INSURANCE);
        if (profile == null && health == null && emergency == null && insurance == null
                && allowed(patientId, Scope.APPOINTMENTS) == null) {
            access.read(patientId, Scope.DOCUMENTS);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        List<String> nextActions = new ArrayList<>();
        if (profile != null && db.sql("select count(*) from patient where id = ? and (blood_group is null or date_of_birth is null)")
                .param(patientId).query(Integer.class).single() > 0) {
            nextActions.add("Complete date of birth and blood group, if known.");
        }
        if (health != null) {
            out.put("active", db.sql("""
                            select e.id, e.type, v.title, v.severity
                            from health_entry e join health_entry_version v on v.entry_id = e.id and v.version = e.current_version
                            where e.patient_id = ? and (? or not e.confidential) and v.status = 'ACTIVE'
                              and e.type in ('ALLERGY','CONDITION','MEDICATION') order by e.type, v.title""")
                    .params(patientId, health.seesConfidential()).query().listOfRows());
            db.sql("""
                            select p.display_name || ' advised a follow-up by ' || to_char(v.follow_up_on, 'DD Mon YYYY') || '.'
                            from encounter e join encounter_version v on v.encounter_id = e.id and v.version = e.signed_version
                            join practitioner p on p.id = e.practitioner_id join appointment a on a.id = e.appointment_id
                            where e.patient_id = ? and (? or not e.confidential) and v.follow_up_on >= current_date - 30
                              and not exists (select 1 from appointment n where n.patient_id = e.patient_id
                                  and n.practitioner_id = e.practitioner_id and n.starts_at > a.starts_at and n.status <> 'CANCELLED')
                            order by v.follow_up_on limit 5""")
                    .params(patientId, health.seesConfidential()).query(String.class).list().forEach(nextActions::add);
        }
        if (emergency != null && db.sql("select count(*) from emergency_contact where patient_id = ?")
                .param(patientId).query(Integer.class).single() == 0) {
            nextActions.add("Add an emergency contact.");
        }
        if (insurance != null && db.sql("""
                        select count(*) from insurance_policy where patient_id = ? and removed_at is null
                          and valid_to between current_date and current_date + 30""")
                .param(patientId).query(Integer.class).single() > 0) {
            nextActions.add("An insurance policy ends within 30 days.");
        }
        if (allowed(patientId, Scope.APPOINTMENTS) != null) {
            out.put("upcoming", db.sql("""
                            select a.id, p.display_name "doctor", f.name "facility", a.starts_at "startsAt", a.status
                            from appointment a join practitioner p on p.id = a.practitioner_id join facility f on f.id = a.facility_id
                            where a.patient_id = ? and a.status in ('BOOKED','CHECKED_IN','IN_CONSULTATION') and a.ends_at > now()
                            order by a.starts_at limit 5""").param(patientId).query().listOfRows());
        }
        out.put("nextActions", nextActions);
        return out;
    }
}
