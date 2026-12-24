package com.oryavena.hospital;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

import static com.oryavena.tenancy.Permission.*;

/** Shifts, theatre bookings, visitors, supplies, equipment, housekeeping and incident reports. No clinical content. */
@RestController
@RequestMapping("/api/v1/hospital/{fid}")
public class OperationsController {
    record Name(@NotBlank @Size(max = 80) String name) {
    }
    record Shift(@NotNull UUID wardId, @NotNull UUID userId, @NotNull Instant startsAt, @NotNull Instant endsAt) {
    }
    record Booking(@NotNull UUID admissionId, @NotNull UUID theatreId, @NotNull UUID surgeonAffiliationId, UUID anaesthetistAffiliationId,
                   @NotBlank @Size(max = 200) String name, @NotNull Instant startsAt, @Min(5) @Max(1440) int minutes) {
    }
    record Reason(@NotBlank @Size(max = 300) String reason) {
    }
    record Visitor(@NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 60) String relation, Boolean attendant,
                   @Min(1) @Max(72) int hours) {
    }
    record Item(@NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 30) String unit, @Min(0) @Max(1_000_000) int reorderLevel) {
    }
    record Movement(@Min(-1_000_000) @Max(1_000_000) int delta, @NotBlank @Size(max = 200) String reason) {
    }
    record Equipment(@NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 80) String serialNo, LocalDate serviceDue) {
    }
    record Service(boolean inService, LocalDate serviceDue, @NotBlank @Size(max = 500) String note) {
    }
    record Task(@NotBlank @Size(max = 200) String description) {
    }
    record Incident(@NotNull @Pattern(regexp = "PATIENT_SAFETY|MEDICATION|FALL|INFECTION|EQUIPMENT|SECURITY|OTHER") String category,
                    @NotNull @Pattern(regexp = "NEAR_MISS|MINOR|MODERATE|SEVERE") String severity,
                    @NotBlank @Size(max = 4000) String description) {
    }

    private final JdbcClient db;
    private final HospitalController hospital;
    private final AuditService audit;

    public OperationsController(JdbcClient db, HospitalController hospital, AuditService audit) {
        this.db = db;
        this.hospital = hospital;
        this.audit = audit;
    }

    private static Date date(LocalDate d) {
        return d == null ? null : Date.valueOf(d);
    }

    private List<Map<String, Object>> rows(String sql, UUID facility) {
        return db.sql(sql).param(facility).query().listOfRows();
    }

    // ---- shifts

    @GetMapping("/shifts")
    List<Map<String, Object>> shifts(@PathVariable UUID fid) {
        hospital.require(fid, HOSPITAL_DESK);
        return rows("""
                select s.id, w.name "ward", u.display_name "nurse", s.starts_at "startsAt", s.ends_at "endsAt" from ward_shift s
                join ward w on w.id = s.ward_id join app_user u on u.id = s.user_id
                where w.facility_id = ? and s.ends_at > now() - interval '12 hours' order by s.starts_at, w.name limit 200""", fid);
    }

    @PostMapping("/shifts")
    @ResponseStatus(HttpStatus.CREATED)
    void addShift(@PathVariable UUID fid, @Valid @RequestBody Shift s) {
        hospital.require(fid, HOSPITAL_SETUP);
        if (!s.endsAt().isAfter(s.startsAt()) || s.endsAt().isAfter(s.startsAt().plusSeconds(86_400))) {
            throw ApiException.badRequest("TIMES", "A shift ends after it starts and lasts at most 24 hours.");
        }
        boolean nurse = db.sql("""
                        select count(*) from membership m join facility f on f.org_id = m.org_id
                        where f.id = ? and m.user_id = ? and m.role = 'NURSE' and m.status = 'ACTIVE'
                          and (m.branch_id is null or m.branch_id = f.branch_id)""").params(fid, s.userId()).query(Integer.class).single() > 0;
        boolean ward = db.sql("select count(*) from ward where id = ? and facility_id = ?").params(s.wardId(), fid)
                .query(Integer.class).single() > 0;
        if (!nurse || !ward) {
            throw ApiException.notFound("Nurse or ward");
        }
        if (db.sql("insert into ward_shift(id, ward_id, user_id, starts_at, ends_at) values (?,?,?,?,?) on conflict do nothing")
                .params(UUID.randomUUID(), s.wardId(), s.userId(), Timestamp.from(s.startsAt()), Timestamp.from(s.endsAt())).update() == 0) {
            throw ApiException.conflict("OVERLAP", "This nurse already has a shift then.", "Change the times.");
        }
    }

    @DeleteMapping("/shifts/{id}")
    void removeShift(@PathVariable UUID fid, @PathVariable UUID id) {
        hospital.require(fid, HOSPITAL_SETUP);
        db.sql("delete from ward_shift s using ward w where w.id = s.ward_id and s.id = ? and w.facility_id = ?").params(id, fid).update();
    }

    // ---- theatre bookings

    @GetMapping("/theatres")
    List<Map<String, Object>> theatres(@PathVariable UUID fid) {
        hospital.require(fid, HOSPITAL_DESK);
        return rows("select id, name from theatre where facility_id = ? order by name", fid);
    }

    @PostMapping("/theatres")
    @ResponseStatus(HttpStatus.CREATED)
    void addTheatre(@PathVariable UUID fid, @Valid @RequestBody Name body) {
        hospital.require(fid, HOSPITAL_SETUP);
        if (db.sql("insert into theatre(id, facility_id, name) values (?,?,?) on conflict do nothing")
                .params(UUID.randomUUID(), fid, body.name().trim()).update() == 0) {
            throw ApiException.conflict("DUPLICATE", "That theatre exists.", "Use another name.");
        }
    }

    @GetMapping("/procedures")
    List<Map<String, Object>> procedures(@PathVariable UUID fid) {
        hospital.require(fid, HOSPITAL_DESK);
        return rows("""
                select c.id, c.name, c.status, c.starts_at "startsAt", c.ends_at "endsAt", t.name "theatre", p.full_name "patient",
                       s.display_name "surgeon", an.display_name "anaesthetist", c.consent_at is not null "consented"
                from procedure_case c join theatre t on t.id = c.theatre_id join admission x on x.id = c.admission_id
                join patient p on p.id = x.patient_id join practitioner s on s.id = c.surgeon_id
                left join practitioner an on an.id = c.anaesthetist_id
                where t.facility_id = ? and c.ends_at > now() - interval '24 hours' order by c.starts_at limit 200""", fid);
    }

    private UUID affiliated(UUID fid, UUID affiliationId) {
        return db.sql("""
                        select a.practitioner_id from affiliation a join listed_practitioner p on p.id = a.practitioner_id
                        where a.id = ? and a.facility_id = ? and a.status = 'ACTIVE'""").params(affiliationId, fid).query(UUID.class)
                .optional().orElseThrow(() -> ApiException.notFound("Doctor"));
    }

    @PostMapping("/procedures")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void book(@PathVariable UUID fid, @Valid @RequestBody Booking b) {
        UUID me = hospital.require(fid, HOSPITAL_DESK);
        if (db.sql("select count(*) from admission where id = ? and facility_id = ? and status in ('APPROVED','ADMITTED')")
                .params(b.admissionId(), fid).query(Integer.class).single() == 0
                || db.sql("select count(*) from theatre where id = ? and facility_id = ?").params(b.theatreId(), fid)
                .query(Integer.class).single() == 0) {
            throw ApiException.notFound("Admission or theatre");
        }
        UUID surgeon = affiliated(fid, b.surgeonAffiliationId());
        UUID anaesthetist = b.anaesthetistAffiliationId() == null ? null : affiliated(fid, b.anaesthetistAffiliationId());
        if (surgeon.equals(anaesthetist)) {
            throw ApiException.badRequest("SAME_PERSON", "The surgeon cannot also be the anaesthetist.");
        }
        // The exclusion constraints cover each role; this covers one doctor booked in the other role at the same time.
        db.sql("select pg_advisory_xact_lock(hashtext(?))").param("theatre:" + fid).query().singleRow();
        Timestamp from = Timestamp.from(b.startsAt()), to = Timestamp.from(b.startsAt().plusSeconds(b.minutes() * 60L));
        for (UUID doctor : anaesthetist == null ? List.of(surgeon) : List.of(surgeon, anaesthetist)) {
            if (db.sql("""
                            select count(*) from procedure_case where status <> 'CANCELLED' and ? in (surgeon_id, anaesthetist_id)
                              and starts_at < ? and ends_at > ?""").params(doctor, to, from).query(Integer.class).single() > 0) {
                throw ApiException.conflict("DOCTOR_BUSY", "A doctor is already in theatre then.", "Change the time or team.");
            }
        }
        UUID id = UUID.randomUUID();
        if (db.sql("""
                        insert into procedure_case(id, admission_id, theatre_id, surgeon_id, anaesthetist_id, name, starts_at, ends_at)
                        values (?,?,?,?,?,?,?,?) on conflict do nothing""")
                .params(id, b.admissionId(), b.theatreId(), surgeon, anaesthetist, b.name().trim(), from, to).update() == 0) {
            throw ApiException.conflict("THEATRE_BUSY", "The theatre is booked then.", "Choose another time.");
        }
        audit.success(me, "PROCEDURE_BOOKED", "PROCEDURE", id, null, null);
    }

    @PostMapping("/procedures/{id}/cancel")
    void cancel(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Reason r) {
        UUID me = hospital.require(fid, HOSPITAL_DESK);
        if (db.sql("""
                        update procedure_case c set status = 'CANCELLED', status_reason = ? from theatre t
                        where t.id = c.theatre_id and c.id = ? and t.facility_id = ? and c.status = 'SCHEDULED'""")
                .params(r.reason(), id, fid).update() == 0) {
            throw ApiException.conflict("NOT_ALLOWED_NOW", "Only a scheduled procedure can be cancelled.", "Refresh.");
        }
        audit.success(me, "PROCEDURE_CANCELLED", "PROCEDURE", id, null, null);
    }

    // ---- visitors

    @GetMapping("/visitors")
    List<Map<String, Object>> visitors(@PathVariable UUID fid) {
        hospital.require(fid, HOSPITAL_DESK);
        return rows("""
                select v.id, v.name, v.relation, v.attendant, v.valid_until "validUntil", p.full_name "patient" from visitor_pass v
                join admission x on x.id = v.admission_id join patient p on p.id = x.patient_id
                where x.facility_id = ? and x.status = 'ADMITTED' and v.revoked_at is null and v.valid_until > now() order by p.full_name""", fid);
    }

    @PostMapping("/admissions/{admissionId}/visitors")
    @ResponseStatus(HttpStatus.CREATED)
    void visitor(@PathVariable UUID fid, @PathVariable UUID admissionId, @Valid @RequestBody Visitor v) {
        UUID me = hospital.require(fid, HOSPITAL_DESK);
        boolean attendant = Boolean.TRUE.equals(v.attendant());
        if (db.sql("""
                        insert into visitor_pass(id, admission_id, name, relation, attendant, valid_until, issued_by)
                        select ?, id, ?, ?, ?, now() + make_interval(hours => ?), ? from admission
                        where id = ? and facility_id = ? and status = 'ADMITTED'""")
                .params(UUID.randomUUID(), v.name().trim(), v.relation().trim(), attendant, v.hours(), me, admissionId, fid).update() == 0) {
            throw ApiException.notFound("Admission");
        }
    }

    @PostMapping("/visitors/{id}/revoke")
    void revoke(@PathVariable UUID fid, @PathVariable UUID id) {
        hospital.require(fid, HOSPITAL_DESK);
        db.sql("update visitor_pass v set revoked_at = now() from admission x where x.id = v.admission_id and v.id = ? and x.facility_id = ?")
                .params(id, fid).update();
    }

    // ---- supplies

    @GetMapping("/supplies")
    List<Map<String, Object>> supplies(@PathVariable UUID fid) {
        hospital.require(fid, HOSPITAL_DESK);
        return rows("""
                select i.id, i.name, i.unit, i.reorder_level "reorderLevel", coalesce(sum(e.delta), 0) "quantity",
                       coalesce(sum(e.delta), 0) <= i.reorder_level "low"
                from stock_item i left join stock_entry e on e.item_id = i.id where i.facility_id = ? group by i.id order by i.name""", fid);
    }

    @PostMapping("/supplies")
    @ResponseStatus(HttpStatus.CREATED)
    void addSupply(@PathVariable UUID fid, @Valid @RequestBody Item i) {
        hospital.require(fid, HOSPITAL_SETUP);
        if (db.sql("insert into stock_item(id, facility_id, name, unit, reorder_level) values (?,?,?,?,?) on conflict do nothing")
                .params(UUID.randomUUID(), fid, i.name().trim(), i.unit().trim(), i.reorderLevel()).update() == 0) {
            throw ApiException.conflict("DUPLICATE", "That item exists.", "Use it.");
        }
    }

    @PostMapping("/supplies/{id}/movements")
    @Transactional
    void move(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Movement m) {
        UUID me = hospital.require(fid, HOSPITAL_DESK);
        db.sql("select id from stock_item where id = ? and facility_id = ? for update").params(id, fid).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.notFound("Item"));
        long have = db.sql("select coalesce(sum(delta), 0) from stock_entry where item_id = ?").param(id).query(Long.class).single();
        if (m.delta() == 0 || have + m.delta() < 0) {
            throw ApiException.badRequest("QUANTITY", "Stock cannot go below zero. " + have + " in stock.");
        }
        db.sql("insert into stock_entry(item_id, delta, reason, actor_id) values (?,?,?,?)").params(id, m.delta(), m.reason().trim(), me).update();
    }

    // ---- equipment

    @GetMapping("/equipment")
    List<Map<String, Object>> equipment(@PathVariable UUID fid) {
        hospital.require(fid, HOSPITAL_DESK);
        return rows("""
                select id, name, serial_no "serialNo", in_service "inService", service_due "serviceDue",
                       service_due <= (now() at time zone 'Asia/Kolkata')::date "due"
                from equipment where facility_id = ? order by name, serial_no""", fid);
    }

    @PostMapping("/equipment")
    @ResponseStatus(HttpStatus.CREATED)
    void addEquipment(@PathVariable UUID fid, @Valid @RequestBody Equipment e) {
        hospital.require(fid, HOSPITAL_SETUP);
        if (db.sql("insert into equipment(id, facility_id, name, serial_no, service_due) values (?,?,?,?,?) on conflict do nothing")
                .params(UUID.randomUUID(), fid, e.name().trim(), e.serialNo().trim(), date(e.serviceDue())).update() == 0) {
            throw ApiException.conflict("DUPLICATE", "That serial number is registered.", "Check it.");
        }
    }

    @PostMapping("/equipment/{id}/service")
    @Transactional
    void service(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Service s) {
        UUID me = hospital.require(fid, HOSPITAL_DESK);
        if (db.sql("update equipment set in_service = ?, service_due = coalesce(?, service_due) where id = ? and facility_id = ?")
                .params(s.inService(), date(s.serviceDue()), id, fid).update() == 0) {
            throw ApiException.notFound("Equipment");
        }
        db.sql("insert into equipment_log(equipment_id, note, actor_id) values (?,?,?)").params(id, s.note().trim(), me).update();
    }

    // ---- housekeeping

    @GetMapping("/housekeeping")
    List<Map<String, Object>> housekeeping(@PathVariable UUID fid) {
        hospital.require(fid, HOSPITAL_DESK);
        return rows("""
                select id, description, bed_id is not null "bed", created_at "createdAt" from housekeeping_task
                where facility_id = ? and status = 'OPEN' order by created_at""", fid);
    }

    @PostMapping("/housekeeping")
    @ResponseStatus(HttpStatus.CREATED)
    void addTask(@PathVariable UUID fid, @Valid @RequestBody Task t) {
        hospital.require(fid, HOSPITAL_DESK);
        db.sql("insert into housekeeping_task(facility_id, description) values (?,?)").params(fid, t.description().trim()).update();
    }

    /** Finishing a bed clean makes the bed available again. */
    @PostMapping("/housekeeping/{id}/done")
    @Transactional
    void done(@PathVariable UUID fid, @PathVariable UUID id) {
        UUID me = hospital.require(fid, HOSPITAL_DESK);
        var bed = db.sql("""
                        update housekeeping_task set status = 'DONE', done_by = ?, done_at = now()
                        where id = ? and facility_id = ? and status = 'OPEN' returning bed_id""").params(me, id, fid).query().listOfRows();
        if (!bed.isEmpty() && bed.getFirst().get("bed_id") != null) {
            db.sql("update bed set state = 'AVAILABLE' where id = ? and state = 'CLEANING'").param(bed.getFirst().get("bed_id")).update();
        }
    }

    // ---- incidents

    /** Any hospital staff member may report; only administrators read and close reports. */
    @PostMapping("/incidents")
    @ResponseStatus(HttpStatus.CREATED)
    void report(@PathVariable UUID fid, @Valid @RequestBody Incident i) {
        UUID me = CurrentUser.get().userId();
        if (db.sql("""
                        select count(*) from membership m join listed_facility f on f.org_id = m.org_id
                        where f.id = ? and f.type = 'HOSPITAL' and m.user_id = ? and m.status = 'ACTIVE'
                          and (m.branch_id is null or m.branch_id = f.branch_id)""").params(fid, me).query(Integer.class).single() == 0) {
            throw ApiException.forbidden();
        }
        UUID id = UUID.randomUUID();
        db.sql("insert into incident(id, facility_id, category, severity, description, reported_by) values (?,?,?,?,?,?)")
                .params(id, fid, i.category(), i.severity(), i.description().trim(), me).update();
        audit.success(me, "INCIDENT_REPORTED", "INCIDENT", id, null, null);
    }

    @GetMapping("/incidents")
    List<Map<String, Object>> incidents(@PathVariable UUID fid) {
        UUID me = hospital.require(fid, HOSPITAL_SETUP);
        audit.success(me, "INCIDENTS_VIEWED", "FACILITY", fid, null, null);
        return rows("""
                select i.id, i.category, i.severity, i.description, i.at, u.display_name "reportedBy", i.review_note "review",
                       i.closed_at "closedAt" from incident i join app_user u on u.id = i.reported_by
                where i.facility_id = ? order by (i.closed_at is not null), i.at desc limit 200""", fid);
    }

    @PostMapping("/incidents/{id}/close")
    void close(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Reason r) {
        UUID me = hospital.require(fid, HOSPITAL_SETUP);
        if (db.sql("update incident set review_note = ?, closed_by = ?, closed_at = now() where id = ? and facility_id = ? and closed_at is null")
                .params(r.reason(), me, id, fid).update() == 0) {
            throw ApiException.conflict("ALREADY_DONE", "Already closed.", "Refresh.");
        }
        audit.success(me, "INCIDENT_CLOSED", "INCIDENT", id, null, null);
    }
}
