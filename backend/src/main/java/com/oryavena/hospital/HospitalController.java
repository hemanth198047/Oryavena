package com.oryavena.hospital;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.security.Crypto;
import com.oryavena.security.CurrentUser;
import com.oryavena.tenancy.AccessPolicy;
import com.oryavena.tenancy.Permission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

import static com.oryavena.tenancy.Permission.*;

/** Front desk, bed management and billing. Nothing here returns clinical content, except to an assigned nurse. */
@RestController
@RequestMapping("/api/v1/hospital")
public class HospitalController {
    static final String CATEGORY = "GENERAL|SEMI_PRIVATE|PRIVATE|HDU|ICU";

    record Department(@NotBlank @Size(max = 120) String name) {
    }
    record Ward(@NotBlank @Size(max = 120) String name, UUID departmentId, @NotNull @Pattern(regexp = CATEGORY) String category,
                @Min(0) @Max(100_000_000) long dailyRate) {
    }
    record Bed(@NotBlank @Size(max = 30) String label) {
    }
    record State(@NotNull @Pattern(regexp = "AVAILABLE|CLEANING|OUT_OF_SERVICE") String state) {
    }
    record Code(@NotBlank @Size(max = 40) String code) {
    }
    record Admit(@NotBlank @Size(max = 30) String localNo, @NotNull UUID affiliationId,
                 @NotNull @Pattern(regexp = "ROUTINE|URGENT|EMERGENCY") String priority,
                 @NotNull @Pattern(regexp = CATEGORY) String category, @Min(1) @Max(365) int expectedDays) {
    }
    record Approve(@Min(0) @Max(10_000_000_000L) long estimate, @Size(max = 500) String note) {
    }
    record Reason(@NotBlank @Size(max = 300) String reason) {
    }
    record Place(UUID bedId) {
    }
    record Member(@NotNull UUID userId) {
    }
    record Entry(@NotNull @Pattern(regexp = "CHARGE|DEPOSIT|ADJUSTMENT") String kind, @NotBlank @Size(max = 200) String description,
                 @Min(-10_000_000_000L) @Max(10_000_000_000L) long amount) {
    }

    private final JdbcClient db;
    private final AccessPolicy policy;
    private final Admissions admissions;
    private final AuditService audit;

    public HospitalController(JdbcClient db, AccessPolicy policy, Admissions admissions, AuditService audit) {
        this.db = db;
        this.policy = policy;
        this.admissions = admissions;
        this.audit = audit;
    }

    UUID require(UUID facilityId, Permission permission) {
        var f = db.sql("select org_id, branch_id from listed_facility where id = ? and type = 'HOSPITAL'")
                .param(facilityId).query().listOfRows().stream().findFirst().orElseThrow(ApiException::forbidden);
        var grants = policy.require((UUID) f.get("org_id"), permission);
        if (grants.stream().noneMatch(g -> g.branchId() == null || g.branchId().equals(f.get("branch_id")))) {
            throw ApiException.forbidden();
        }
        return CurrentUser.get().userId();
    }

    @GetMapping("/facilities")
    List<Map<String, Object>> facilities() {
        return db.sql("""
                        select f.id, f.name, f.city,
                          bool_or(m.role in ('ORG_ADMIN','BRANCH_ADMIN')) "setup",
                          bool_or(m.role in ('ORG_ADMIN','BRANCH_ADMIN','RECEPTIONIST','NURSE')) "desk",
                          bool_or(m.role in ('ORG_ADMIN','BRANCH_ADMIN','BILLING')) "billing",
                          bool_or(m.role = 'NURSE') "nurse"
                        from listed_facility f join membership m on m.org_id = f.org_id
                             and (m.branch_id is null or m.branch_id = f.branch_id)
                        where f.type = 'HOSPITAL' and m.user_id = ? and m.status = 'ACTIVE'
                          and m.role in ('ORG_ADMIN','BRANCH_ADMIN','RECEPTIONIST','NURSE','BILLING')
                        group by f.id, f.name, f.city order by f.name""").param(CurrentUser.get().userId()).query().listOfRows();
    }

    // ---- setup

    @PostMapping("/{fid}/departments")
    @ResponseStatus(HttpStatus.CREATED)
    void addDepartment(@PathVariable UUID fid, @Valid @RequestBody Department d) {
        require(fid, HOSPITAL_SETUP);
        if (db.sql("insert into department(id, facility_id, name) values (?,?,?) on conflict do nothing")
                .params(UUID.randomUUID(), fid, d.name().trim()).update() == 0) {
            throw ApiException.conflict("DUPLICATE", "That department exists.", "Use another name.");
        }
    }

    @GetMapping("/{fid}/departments")
    List<Map<String, Object>> departments(@PathVariable UUID fid) {
        require(fid, HOSPITAL_SETUP);
        return db.sql("select id, name from department where facility_id = ? order by name").param(fid).query().listOfRows();
    }

    @PostMapping("/{fid}/wards")
    @ResponseStatus(HttpStatus.CREATED)
    void addWard(@PathVariable UUID fid, @Valid @RequestBody Ward w) {
        require(fid, HOSPITAL_SETUP);
        if (w.departmentId() != null && db.sql("select count(*) from department where id = ? and facility_id = ?")
                .params(w.departmentId(), fid).query(Integer.class).single() == 0) {
            throw ApiException.notFound("Department");
        }
        if (db.sql("""
                        insert into ward(id, facility_id, department_id, name, category, daily_rate_minor)
                        values (?,?,?,?,?,?) on conflict do nothing""")
                .params(UUID.randomUUID(), fid, w.departmentId(), w.name().trim(), w.category(), w.dailyRate()).update() == 0) {
            throw ApiException.conflict("DUPLICATE", "That ward exists.", "Use another name.");
        }
    }

    @PostMapping("/{fid}/wards/{wardId}/beds")
    @ResponseStatus(HttpStatus.CREATED)
    void addBed(@PathVariable UUID fid, @PathVariable UUID wardId, @Valid @RequestBody Bed b) {
        require(fid, HOSPITAL_SETUP);
        if (db.sql("insert into bed(id, ward_id, label) select ?, id, ? from ward where id = ? and facility_id = ? on conflict do nothing")
                .params(UUID.randomUUID(), b.label().trim(), wardId, fid).update() == 0) {
            throw ApiException.conflict("DUPLICATE", "That bed already exists in the ward.", "Use another label.");
        }
    }

    // ---- bed board

    @GetMapping("/{fid}/board")
    List<Map<String, Object>> board(@PathVariable UUID fid) {
        require(fid, HOSPITAL_DESK);
        admissions.expireReservations();
        var wards = db.sql("""
                        select w.id, w.name, w.category, w.daily_rate_minor "dailyRateMinor", d.name "department"
                        from ward w left join department d on d.id = w.department_id where w.facility_id = ? order by w.name""")
                .param(fid).query().listOfRows();
        wards.forEach(w -> w.put("beds", db.sql("""
                        select b.id, b.label, case when a.kind is null then b.state else a.kind end "state",
                               p.full_name "patient", h.local_no "localNo"
                        from bed b left join bed_assignment a on a.bed_id = b.id and a.to_at is null
                        left join admission x on x.id = a.admission_id left join patient p on p.id = x.patient_id
                        left join hospital_patient h on h.patient_id = x.patient_id and h.facility_id = x.facility_id
                        where b.ward_id = ? order by b.label""").param(w.get("id")).query().listOfRows()));
        return wards;
    }

    @PutMapping("/{fid}/beds/{bedId}/state")
    @Transactional
    void bedState(@PathVariable UUID fid, @PathVariable UUID bedId, @Valid @RequestBody State s) {
        require(fid, HOSPITAL_DESK);
        if (db.sql("""
                        update bed b set state = ? from ward w where w.id = b.ward_id and b.id = ? and w.facility_id = ?
                          and not exists (select 1 from bed_assignment a where a.bed_id = b.id and a.to_at is null)""")
                .params(s.state(), bedId, fid).update() == 0) {
            throw ApiException.conflict("BED_IN_USE", "The bed is occupied or reserved.", "Move the patient first.");
        }
    }

    // ---- registration and admission

    /** The patient shows a short-lived code from their app, so staff never search for people by name. */
    @PostMapping("/{fid}/registrations")
    @Transactional
    Map<String, Object> register(@PathVariable UUID fid, @Valid @RequestBody Code body) {
        UUID me = require(fid, HOSPITAL_DESK);
        UUID patient = db.sql("""
                        update registration_code set used_at = now() where code_hash = ? and used_at is null and expires_at > now()
                        returning patient_id""").param(Crypto.sha256(body.code().trim().toUpperCase(Locale.ROOT)))
                .query(UUID.class).optional()
                .orElseThrow(() -> ApiException.badRequest("BAD_CODE", "That code is wrong, used or expired."));
        db.sql("""
                        insert into hospital_patient(facility_id, patient_id, local_no, registered_by)
                        values (?, ?, 'UH' || lpad(nextval('hospital_patient_no')::text, 7, '0'), ?) on conflict do nothing""")
                .params(fid, patient, me).update();
        audit.success(me, "PATIENT_REGISTERED", "PATIENT", patient, null, null);
        return db.sql("""
                        select h.local_no "localNo", p.full_name "name", p.date_of_birth "dateOfBirth", p.sex
                        from hospital_patient h join patient p on p.id = h.patient_id where h.facility_id = ? and h.patient_id = ?""")
                .params(fid, patient).query().singleRow();
    }

    @GetMapping("/{fid}/doctors")
    List<Map<String, Object>> doctors(@PathVariable UUID fid) {
        require(fid, HOSPITAL_DESK);
        return db.sql("""
                        select a.id "affiliationId", p.display_name "name" from affiliation a
                        join listed_practitioner p on p.id = a.practitioner_id
                        where a.facility_id = ? and a.status = 'ACTIVE' order by p.display_name""").param(fid).query().listOfRows();
    }

    /** Direct or emergency admission of a registered patient, under an attending doctor of this hospital. */
    @PostMapping("/{fid}/admissions")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void create(@PathVariable UUID fid, @Valid @RequestBody Admit body) {
        UUID me = require(fid, HOSPITAL_DESK);
        var patient = db.sql("select patient_id from hospital_patient where facility_id = ? and local_no = ?")
                .params(fid, body.localNo().trim().toUpperCase(Locale.ROOT)).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.notFound("Hospital number"));
        var attending = db.sql("""
                        select a.practitioner_id from affiliation a join listed_practitioner p on p.id = a.practitioner_id
                        where a.id = ? and a.facility_id = ? and a.status = 'ACTIVE'""").params(body.affiliationId(), fid)
                .query(UUID.class).optional().orElseThrow(() -> ApiException.notFound("Doctor"));
        UUID id = UUID.randomUUID();
        if (db.sql("""
                        insert into admission(id, facility_id, patient_id, attending_id, priority, category, expected_days, created_by)
                        values (?,?,?,?,?,?,?,?) on conflict do nothing""")
                .params(id, fid, patient, attending, body.priority(), body.category(), body.expectedDays(), me).update() == 0) {
            throw ApiException.conflict("ALREADY_OPEN", "This patient already has an open admission here.", "Use that one.");
        }
        admissions.event(id, me, "REQUESTED", null);
        admissions.tellDoctor(attending, "An admission was opened under your name");
    }

    @GetMapping("/{fid}/admissions")
    List<Map<String, Object>> list(@PathVariable UUID fid) {
        UUID me = require(fid, HOSPITAL_DESK_OR_BILLING(fid));
        var list = db.sql("""
                        select x.id, x.status, x.priority, x.category, x.expected_days "expectedDays", x.status_reason "reason",
                               x.estimate_minor "estimateMinor", x.admitted_at "admittedAt", x.discharged_at "dischargedAt",
                               x.created_at "createdAt", p.full_name "patient", h.local_no "localNo", d.display_name "doctor",
                               exists (select 1 from discharge_summary s where s.admission_id = x.id and s.signed and s.version =
                                   (select max(version) from discharge_summary y where y.admission_id = x.id)) "summarySigned"
                        from admission x join patient p on p.id = x.patient_id join practitioner d on d.id = x.attending_id
                        left join hospital_patient h on h.patient_id = x.patient_id and h.facility_id = x.facility_id
                        where x.facility_id = ?
                        order by (x.status in ('DISCHARGED','DECLINED','CANCELLED')), x.priority = 'EMERGENCY' desc, x.created_at
                        limit 200""").param(fid).query().listOfRows();
        list.forEach(a -> admissions.currentBed((UUID) a.get("id")).ifPresent(b -> a.put("bed", b)));
        audit.success(me, "ADMISSIONS_VIEWED", "FACILITY", fid, null, null);
        return list;
    }

    private Permission HOSPITAL_DESK_OR_BILLING(UUID fid) {
        boolean billingOnly = db.sql("""
                        select not exists (select 1 from membership m join facility f on f.org_id = m.org_id
                          where f.id = ? and m.user_id = ? and m.status = 'ACTIVE' and m.role <> 'BILLING')""")
                .params(fid, CurrentUser.get().userId()).query(Boolean.class).single();
        return billingOnly ? HOSPITAL_BILLING : HOSPITAL_DESK;
    }

    private Map<String, Object> admission(UUID fid, UUID id, String... from) {
        var a = db.sql("select * from admission where id = ? and facility_id = ? for update").params(id, fid).query()
                .listOfRows().stream().findFirst().orElseThrow(() -> ApiException.notFound("Admission"));
        if (from.length > 0 && !Arrays.asList(from).contains((String) a.get("status"))) {
            throw ApiException.conflict("NOT_ALLOWED_NOW", "That step does not apply to this admission now.", "Refresh the list.");
        }
        return a;
    }

    @PostMapping("/{fid}/admissions/{id}/approve")
    @Transactional
    void approve(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Approve body) {
        UUID me = require(fid, HOSPITAL_DESK);
        var a = admission(fid, id, "REQUESTED");
        db.sql("update admission set status = 'APPROVED', estimate_minor = ?, estimate_note = ? where id = ?")
                .params(body.estimate(), body.note(), id).update();
        admissions.event(id, me, "APPROVED", null);
        admissions.tellPatient((UUID) a.get("patient_id"), "Your admission was accepted. See the cost estimate");
    }

    @PostMapping("/{fid}/admissions/{id}/decline")
    @Transactional
    void decline(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Reason r) {
        UUID me = require(fid, HOSPITAL_DESK);
        var a = admission(fid, id, "REQUESTED", "APPROVED");
        db.sql("update admission set status = 'DECLINED', status_reason = ? where id = ?").params(r.reason(), id).update();
        db.sql("update bed_assignment set to_at = now() where admission_id = ? and to_at is null").param(id).update();
        admissions.event(id, me, "DECLINED", r.reason());
        admissions.tellPatient((UUID) a.get("patient_id"), "An admission could not be arranged");
        admissions.tellDoctor((UUID) a.get("attending_id"), "An admission you are attending was declined");
    }

    @PostMapping("/{fid}/admissions/{id}/reserve")
    @Transactional
    void reserve(@PathVariable UUID fid, @PathVariable UUID id, @RequestBody Place body) {
        UUID me = require(fid, HOSPITAL_DESK);
        admission(fid, id, "APPROVED");
        admissions.assign(fid, id, bed(body), true);
        admissions.event(id, me, "BED_RESERVED", null);
    }

    private static UUID bed(Place p) {
        if (p.bedId() == null) {
            throw ApiException.badRequest("BED", "Choose a bed.");
        }
        return p.bedId();
    }

    /** Emergencies need no prior approval or estimate. */
    @PostMapping("/{fid}/admissions/{id}/admit")
    @Transactional
    void admit(@PathVariable UUID fid, @PathVariable UUID id, @RequestBody Place body) {
        UUID me = require(fid, HOSPITAL_DESK);
        var a = admission(fid, id, "REQUESTED", "APPROVED");
        if (a.get("status").equals("REQUESTED") && !a.get("priority").equals("EMERGENCY")) {
            throw ApiException.conflict("APPROVE_FIRST", "Accept the request and give an estimate first.", "Only emergencies skip this.");
        }
        if (db.sql("select count(*) from admission where patient_id = ? and status = 'ADMITTED'").param(a.get("patient_id"))
                .query(Integer.class).single() > 0) {
            throw ApiException.conflict("ALREADY_ADMITTED", "This patient is recorded as admitted elsewhere.", "Ask for that stay to be closed.");
        }
        admissions.assign(fid, id, bed(body), false);
        db.sql("update admission set status = 'ADMITTED', admitted_at = now() where id = ?").param(id).update();
        admissions.event(id, me, "ADMITTED", null);
        admissions.tellDoctor((UUID) a.get("attending_id"), "Your patient has been admitted");
    }

    @PostMapping("/{fid}/admissions/{id}/transfer")
    @Transactional
    void transfer(@PathVariable UUID fid, @PathVariable UUID id, @RequestBody Place body) {
        UUID me = require(fid, HOSPITAL_DESK);
        admission(fid, id, "ADMITTED");
        var old = admissions.currentBed(id).map(b -> (UUID) b.get("bedId")).orElse(null);
        admissions.assign(fid, id, bed(body), false);
        if (old != null) {
            db.sql("update bed set state = 'CLEANING' where id = ?").param(old).update();
        }
        admissions.event(id, me, "TRANSFERRED", null);
    }

    /** Carries out a signed discharge summary. Money owed never blocks it. */
    @PostMapping("/{fid}/admissions/{id}/discharge")
    @Transactional
    void discharge(@PathVariable UUID fid, @PathVariable UUID id) {
        UUID me = require(fid, HOSPITAL_DESK);
        var a = admission(fid, id, "ADMITTED");
        var summary = admissions.summary(id, false).filter(s -> (boolean) s.get("signed")).orElseThrow(() ->
                ApiException.conflict("SUMMARY_NOT_SIGNED", "The attending doctor has not signed the discharge summary.",
                        "Ask the doctor to sign it."));
        if (db.sql("select count(*) from procedure_case where admission_id = ? and status = 'IN_PROGRESS'").param(id)
                .query(Integer.class).single() > 0) {
            throw ApiException.conflict("IN_THEATRE", "A procedure is still recorded as in progress.", "The theatre team closes it first.");
        }
        UUID patient = (UUID) a.get("patient_id");
        var bed = admissions.currentBed(id).map(b -> (UUID) b.get("bedId")).orElse(null);
        db.sql("update admission set status = 'DISCHARGED', discharged_at = now() where id = ?").param(id).update();
        db.sql("update bed_assignment set to_at = now() where admission_id = ? and to_at is null").param(id).update();
        if (bed != null) {
            db.sql("update bed set state = 'CLEANING' where id = ?").param(bed).update();
        }
        db.sql("update procedure_case set status = 'CANCELLED', status_reason = 'Patient discharged' where admission_id = ? and status = 'SCHEDULED'")
                .param(id).update();
        db.sql("update visitor_pass set revoked_at = now() where admission_id = ? and revoked_at is null").param(id).update();
        db.sql("delete from care_team where admission_id = ?").param(id).update();
        admissions.event(id, me, "DISCHARGED", (String) summary.get("outcome"));
        if (summary.get("outcome").equals("DIED")) {
            // No messages or reminders about someone who has died.
            db.sql("""
                            update appointment set status = 'CANCELLED', cancelled_by = 'PROVIDER', cancel_reason = 'Closed'
                            where patient_id = ? and status = 'BOOKED' and starts_at > now()""").param(patient).update();
            db.sql("update waitlist set status = 'CLOSED' where patient_id = ?").param(patient).update();
        } else {
            admissions.tellPatient(patient, "Your discharge summary is ready");
        }
        audit.success(me, "DISCHARGED", "ADMISSION", id, null, null);
    }

    // ---- care team

    @GetMapping("/{fid}/nurses")
    List<Map<String, Object>> nurses(@PathVariable UUID fid) {
        require(fid, HOSPITAL_DESK);
        return db.sql("""
                        select distinct u.id "userId", u.display_name "name" from membership m join facility f on f.org_id = m.org_id
                        join app_user u on u.id = m.user_id
                        where f.id = ? and m.status = 'ACTIVE' and m.role = 'NURSE' and (m.branch_id is null or m.branch_id = f.branch_id)
                        order by u.display_name""").param(fid).query().listOfRows();
    }

    @PostMapping("/{fid}/admissions/{id}/care-team")
    @Transactional
    void assignNurse(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Member body) {
        UUID me = require(fid, HOSPITAL_DESK);
        admission(fid, id, "ADMITTED");
        if (nurses(fid).stream().noneMatch(n -> n.get("userId").equals(body.userId()))) {
            throw ApiException.notFound("Nurse");
        }
        db.sql("insert into care_team(admission_id, user_id, added_by) values (?,?,?) on conflict do nothing")
                .params(id, body.userId(), me).update();
        admissions.event(id, me, "NURSE_ASSIGNED", null);
    }

    /** A nurse sees only the stays they are assigned to. */
    @GetMapping("/{fid}/my-patients")
    List<Map<String, Object>> myPatients(@PathVariable UUID fid) {
        UUID me = require(fid, WARD_CARE);
        var list = db.sql("""
                        select x.id, p.full_name "patient", p.date_of_birth "dateOfBirth", d.display_name "doctor", x.reason
                        from care_team c join admission x on x.id = c.admission_id join patient p on p.id = x.patient_id
                        join practitioner d on d.id = x.attending_id
                        where c.user_id = ? and x.facility_id = ? and x.status = 'ADMITTED' order by p.full_name""")
                .params(me, fid).query().listOfRows();
        list.forEach(a -> {
            UUID id = (UUID) a.get("id");
            admissions.currentBed(id).ifPresent(b -> a.put("bed", b));
            a.put("allergies", db.sql("""
                            select v.title from admission x join health_entry h on h.patient_id = x.patient_id
                            join health_entry_version v on v.entry_id = h.id and v.version = h.current_version
                            where x.id = ? and h.type in ('ALLERGY','ADVERSE_REACTION') and v.status = 'ACTIVE'
                              and not h.confidential""").param(id).query(String.class).list());
            audit.success(me, "INPATIENT_VIEWED", "ADMISSION", id, null, null);
        });
        return list;
    }

    // ---- billing

    @GetMapping("/{fid}/admissions/{id}/bill")
    Map<String, Object> bill(@PathVariable UUID fid, @PathVariable UUID id) {
        UUID me = require(fid, HOSPITAL_BILLING);
        admission(fid, id);
        audit.success(me, "BILL_VIEWED", "ADMISSION", id, null, null);
        return admissions.bill(id);
    }

    @PostMapping("/{fid}/admissions/{id}/ledger")
    @ResponseStatus(HttpStatus.CREATED)
    void ledger(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Entry e) {
        UUID me = require(fid, HOSPITAL_BILLING);
        if (e.amount() == 0 || (e.amount() < 0 && !e.kind().equals("ADJUSTMENT"))) {
            throw ApiException.badRequest("AMOUNT", "Use a positive amount, or an adjustment to reduce the bill.");
        }
        if (db.sql("""
                        insert into admission_ledger(admission_id, kind, description, amount_minor, actor_id)
                        select id, ?, ?, ?, ? from admission where id = ? and facility_id = ? and status in ('APPROVED','ADMITTED','DISCHARGED')""")
                .params(e.kind(), e.description().trim(), e.amount(), me, id, fid).update() == 0) {
            throw ApiException.conflict("NOT_BILLABLE", "Nothing can be billed to this admission.", "Refresh the list.");
        }
        audit.success(me, "BILL_ENTRY", "ADMISSION", id, null, null);
    }
}
