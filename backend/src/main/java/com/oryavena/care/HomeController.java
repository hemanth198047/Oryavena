package com.oryavena.care;

import com.oryavena.audit.AuditService;
import com.oryavena.clinical.Clinicians;
import com.oryavena.common.ApiException;
import com.oryavena.notification.Notifications;
import com.oryavena.security.CurrentUser;
import com.oryavena.security.Crypto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static com.oryavena.tenancy.Permission.*;

/** Home visit providers: services, assignment, check-in and out, incidents. */
@RestController
@RequestMapping("/api/v1")
public class HomeController {
    static final int CODE_TRIES = 5;

    record Service(@NotNull UUID branchId, @NotNull @Pattern(regexp = "PHYSIOTHERAPY|OCCUPATIONAL|SPEECH|ELDER_COMPANION") String kind,
                   @NotBlank @Size(max = 120) String name, @Min(0) @Max(10_000_000) long fee,
                   @NotNull @DecimalMin("-90") @DecimalMax("90") Double baseLat, @NotNull @DecimalMin("-180") @DecimalMax("180") Double baseLng,
                   @Min(1) @Max(100) int radiusKm) {
    }
    record Assign(@NotNull UUID userId) {
    }
    record Reason(@NotBlank @Size(max = 300) String text) {
    }
    record CheckIn(@NotBlank @Size(max = 6) String code) {
    }
    record CheckOut(@NotBlank @Size(max = 2000) String note) {
    }
    record Incident(@NotBlank @Size(max = 2000) String detail, @NotNull Boolean urgent) {
    }
    record Payment(@NotNull @Pattern(regexp = "CASH|UPI|CARD|BANK") String method) {
    }

    private final JdbcClient db;
    private final CareAccess access;
    private final AuditService audit;
    private final Notifications notifications;
    private final Clinicians clinicians;
    private final Crypto crypto;

    public HomeController(JdbcClient db, CareAccess access, AuditService audit, Notifications notifications,
                          Clinicians clinicians, Crypto crypto) {
        this.db = db;
        this.access = access;
        this.audit = audit;
        this.notifications = notifications;
        this.clinicians = clinicians;
        this.crypto = crypto;
    }

    @PostMapping("/home-care/{org}/services")
    @ResponseStatus(HttpStatus.CREATED)
    void addService(@PathVariable UUID org, @Valid @RequestBody Service s) {
        access.require(org, s.branchId(), CARE_MANAGE);
        access.branchExists(org, s.branchId());
        db.sql("""
                        insert into home_service(id, org_id, branch_id, kind, name, fee_minor, base_lat, base_lng, radius_km)
                        values (?,?,?,?,?,?,?,?,?)""")
                .params(UUID.randomUUID(), org, s.branchId(), s.kind(), s.name().trim(), s.fee(), s.baseLat(), s.baseLng(), s.radiusKm()).update();
    }

    @GetMapping("/home-care/{org}/services")
    List<Map<String, Object>> services(@PathVariable UUID org) {
        var branches = access.branches(org, CARE_DESK);
        return db.sql("""
                        select id, kind, name, fee_minor "feeMinor", radius_km "radiusKm", active from home_service
                        where org_id = :org and branch_id in (:branches) order by name""")
                .param("org", org).param("branches", branches).query().listOfRows();
    }

    @GetMapping("/home-care/{org}/visits")
    List<Map<String, Object>> visits(@PathVariable UUID org) {
        var branches = access.branches(org, CARE_DESK);
        var list = db.sql("""
                        select v.id, p.full_name "patient", s.name "service", s.kind, v.wanted_at "wantedAt", v.status, v.fee_minor "feeMinor",
                               v.paid_at "paidAt", u.display_name "worker", v.checked_in_at "checkedInAt", v.checked_out_at "checkedOutAt"
                        from home_visit v join patient p on p.id = v.patient_id join home_service s on s.id = v.service_id
                        left join app_user u on u.id = v.worker_user_id
                        where v.org_id = :org and v.branch_id in (:branches) order by v.wanted_at desc limit 100""")
                .param("org", org).param("branches", branches).query().listOfRows();
        list.forEach(v -> v.put("incidents", incidents((UUID) v.get("id"))));
        return list;
    }

    private List<Map<String, Object>> incidents(UUID visitId) {
        return db.sql("select id, urgent, detail, at, resolution from visit_incident where visit_id = ? order by at")
                .param(visitId).query().listOfRows();
    }

    private Map<String, Object> visit(UUID id) {
        return db.sql("select v.*, s.kind from home_visit v join home_service s on s.id = v.service_id where v.id = ? for update of v")
                .param(id).query().listOfRows().stream().findFirst().orElseThrow(ApiException::forbidden);
    }

    private Map<String, Object> desk(UUID id) {
        var v = visit(id);
        access.require((UUID) v.get("org_id"), (UUID) v.get("branch_id"), CARE_DESK);
        return v;
    }

    private Map<String, Object> mine(UUID id) {
        var v = visit(id);
        access.require((UUID) v.get("org_id"), (UUID) v.get("branch_id"), CARE_WORK);
        if (!CurrentUser.get().userId().equals(v.get("worker_user_id"))) {
            throw ApiException.forbidden();
        }
        return v;
    }

    private static ApiException moved() {
        return ApiException.conflict("WRONG_STATE", "The visit has moved on.", "Refresh the list.");
    }

    @PostMapping("/home-visits/{id}/assign")
    @Transactional
    void assign(@PathVariable UUID id, @Valid @RequestBody Assign a) {
        var v = desk(id);
        if (!access.qualified((UUID) v.get("org_id"), a.userId(), (String) v.get("kind"))) {
            throw ApiException.conflict("NOT_QUALIFIED", "That person has no checked credential for this service.", "Choose someone else.");
        }
        if (db.sql("update home_visit set status = 'ASSIGNED', worker_user_id = ?, code_attempts = 0 where id = ? and status in ('REQUESTED','ASSIGNED')")
                .params(a.userId(), id).update() == 0) {
            throw moved();
        }
        audit.success(CurrentUser.get().userId(), "HOME_VISIT_ASSIGNED", "HOME_VISIT", id, a.userId(), (UUID) v.get("org_id"));
        notifications.send(a.userId(), "A home visit was assigned to you.", "/care-work");
        clinicians.tell((UUID) v.get("patient_id"), "A care worker was assigned to your home visit.");
    }

    @PostMapping("/home-visits/{id}/decline")
    @Transactional
    void decline(@PathVariable UUID id, @Valid @RequestBody Reason r) {
        var v = desk(id);
        if (db.sql("update home_visit set status = 'DECLINED', decline_reason = ? where id = ? and status in ('REQUESTED','ASSIGNED')")
                .params(r.text().trim(), id).update() == 0) {
            throw moved();
        }
        clinicians.tell((UUID) v.get("patient_id"), "Your home visit could not be arranged.");
    }

    @PostMapping("/home-visits/{id}/payment")
    @Transactional
    void paid(@PathVariable UUID id, @Valid @RequestBody Payment p) {
        var v = desk(id);
        if (db.sql("update home_visit set paid_at = now(), payment_method = ? where id = ? and status = 'COMPLETED' and paid_at is null")
                .params(p.method(), id).update() == 0) {
            throw moved();
        }
        audit.success(CurrentUser.get().userId(), "HOME_VISIT_PAYMENT_RECORDED", "HOME_VISIT", id, null, (UUID) v.get("org_id"));
    }

    @PostMapping("/visit-incidents/{incidentId}/resolve")
    @Transactional
    void resolve(@PathVariable UUID incidentId, @Valid @RequestBody Reason r) {
        UUID id = db.sql("select visit_id from visit_incident where id = ?").param(incidentId).query(UUID.class).optional()
                .orElseThrow(ApiException::forbidden);
        desk(id);
        db.sql("update visit_incident set resolution = ?, resolved_by = ?, resolved_at = now() where id = ? and resolved_at is null")
                .params(r.text().trim(), CurrentUser.get().userId(), incidentId).update();
    }

    // ---- the assigned worker

    @GetMapping("/care-work/visits")
    List<Map<String, Object>> assigned() {
        UUID me = CurrentUser.get().userId();
        var list = db.sql("""
                        select v.id, v.org_id, v.branch_id, p.full_name "patient", s.name "service", v.wanted_at "wantedAt", v.status, v.note, v.address
                        from home_visit v join patient p on p.id = v.patient_id join home_service s on s.id = v.service_id
                        where v.worker_user_id = ? and v.status in ('ASSIGNED','CHECKED_IN') order by v.wanted_at""")
                .param(me).query().listOfRows();
        list.forEach(v -> {
            access.require((UUID) v.remove("org_id"), (UUID) v.remove("branch_id"), CARE_WORK);
            v.put("address", new String(crypto.decrypt((byte[]) v.get("address")), StandardCharsets.UTF_8));
        });
        return list;
    }

    /** The household reads the code to the worker at the door, which confirms both are the right people. */
    @PostMapping("/home-visits/{id}/check-in")
    @Transactional(noRollbackFor = ApiException.class)
    void checkIn(@PathVariable UUID id, @Valid @RequestBody CheckIn c) {
        var v = mine(id);
        if (!v.get("status").equals("ASSIGNED")) {
            throw moved();
        }
        if ((Integer) v.get("code_attempts") >= CODE_TRIES) {
            throw ApiException.conflict("CODE_LOCKED", "Too many wrong codes.", "Ask your office to assign the visit again.");
        }
        if (!c.code().trim().equals(v.get("code"))) {
            db.sql("update home_visit set code_attempts = code_attempts + 1 where id = ?").param(id).update();
            throw ApiException.badRequest("WRONG_CODE", "That code does not match.");
        }
        db.sql("update home_visit set status = 'CHECKED_IN', checked_in_at = now() where id = ?").param(id).update();
        clinicians.tell((UUID) v.get("patient_id"), "The care worker has checked in.");
    }

    @PostMapping("/home-visits/{id}/check-out")
    @Transactional
    void checkOut(@PathVariable UUID id, @Valid @RequestBody CheckOut c) {
        var v = mine(id);
        if (db.sql("update home_visit set status = 'COMPLETED', checked_out_at = now(), visit_note = ? where id = ? and status = 'CHECKED_IN'")
                .params(c.note().trim(), id).update() == 0) {
            throw moved();
        }
        clinicians.tell((UUID) v.get("patient_id"), "The home visit is complete.");
    }

    @PostMapping("/home-visits/{id}/incidents")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void incident(@PathVariable UUID id, @Valid @RequestBody Incident i) {
        var v = mine(id);
        db.sql("insert into visit_incident(id, visit_id, urgent, detail, reported_by) values (?,?,?,?,?)")
                .params(UUID.randomUUID(), id, i.urgent(), i.detail().trim(), CurrentUser.get().userId()).update();
        db.sql("""
                        select distinct user_id from membership where org_id = ? and status = 'ACTIVE' and role in ('ORG_ADMIN','BRANCH_ADMIN','RECEPTIONIST')
                          and (branch_id is null or branch_id = ?)""").params(v.get("org_id"), v.get("branch_id")).query(UUID.class).list()
                .forEach(u -> notifications.send(u, i.urgent() ? "URGENT: a home visit incident was reported." : "A home visit incident was reported.", "/care-desk"));
    }
}
