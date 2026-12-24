package com.oryavena.care;

import com.oryavena.audit.AuditService;
import com.oryavena.clinical.Clinicians;
import com.oryavena.common.ApiException;
import com.oryavena.notification.Notifications;
import com.oryavena.security.CurrentUser;
import com.oryavena.security.Crypto;
import com.oryavena.tenancy.Permission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static com.oryavena.tenancy.Permission.*;

/** Therapy providers: packages, enrolments, sessions, care plans, exercises and refunds. */
@RestController
@RequestMapping("/api/v1")
public class TherapyController {
    record Package(@NotNull UUID branchId, @NotBlank @Size(max = 120) String name,
                   @NotNull @Pattern(regexp = "PHYSIOTHERAPY|OCCUPATIONAL|SPEECH|MENTAL_HEALTH|NUTRITION|YOGA_NATUROPATHY|AYURVEDA") String discipline,
                   @Min(1) @Max(100) int sessions, @Min(1) @Max(730) int validityDays, @Min(0) @Max(100_000_000) long price,
                   @Min(0) @Max(168) int cancelHours) {
    }
    record Payment(@NotNull @Pattern(regexp = "CASH|UPI|CARD|BANK") String method, @Size(max = 80) String reference) {
    }
    record Assign(@NotNull UUID userId) {
    }
    record Session(@NotNull Instant startsAt, @Min(15) @Max(240) int minutes, @NotNull @Pattern(regexp = "CLINIC|HOME") String mode,
                   @Size(max = 500) String address) {
    }
    record Plan(@NotBlank @Size(max = 4000) String assessment, @Size(max = 2000) String precautions, @NotBlank @Size(max = 2000) String goals) {
    }
    record Result(@NotNull @Pattern(regexp = "COMPLETED|MISSED") String status, @NotBlank @Size(max = 4000) String note) {
    }
    record Score(@NotBlank @Size(max = 80) String measure, @NotNull @DecimalMin("-10000") @DecimalMax("10000") BigDecimal score) {
    }
    record Exercise(@NotBlank @Size(max = 120) String title, @NotBlank @Size(max = 1000) String instructions, @Min(1) @Max(10) int perDay) {
    }
    record Decision(@NotNull Boolean approve, @Size(max = 80) String reference) {
    }

    private final JdbcClient db;
    private final CareAccess access;
    private final AuditService audit;
    private final Notifications notifications;
    private final Clinicians clinicians;
    private final Crypto crypto;
    private final Therapy therapy;

    public TherapyController(JdbcClient db, CareAccess access, AuditService audit, Notifications notifications,
                             Clinicians clinicians, Crypto crypto, Therapy therapy) {
        this.db = db;
        this.access = access;
        this.audit = audit;
        this.notifications = notifications;
        this.clinicians = clinicians;
        this.crypto = crypto;
        this.therapy = therapy;
    }

    // ---- packages

    @PostMapping("/therapy/{org}/packages")
    @ResponseStatus(HttpStatus.CREATED)
    void addPackage(@PathVariable UUID org, @Valid @RequestBody Package p) {
        access.require(org, p.branchId(), CARE_MANAGE);
        access.branchExists(org, p.branchId());
        db.sql("""
                        insert into therapy_package(id, org_id, branch_id, name, discipline, sessions, validity_days, price_minor, cancel_hours)
                        values (?,?,?,?,?,?,?,?,?)""")
                .params(UUID.randomUUID(), org, p.branchId(), p.name().trim(), p.discipline(), p.sessions(), p.validityDays(),
                        p.price(), p.cancelHours()).update();
    }

    @GetMapping("/therapy/{org}/packages")
    List<Map<String, Object>> packages(@PathVariable UUID org) {
        var branches = access.branches(org, CARE_DESK);
        return db.sql("""
                        select p.id, p.name, p.discipline, p.sessions, p.validity_days "validityDays", p.price_minor "priceMinor",
                               p.cancel_hours "cancelHours", p.active, b.name "branch"
                        from therapy_package p join branch b on b.id = p.branch_id
                        where p.org_id = :org and p.branch_id in (:branches) order by p.name""")
                .param("org", org).param("branches", branches).query().listOfRows();
    }

    @PostMapping("/therapy/{org}/packages/{id}/withdraw")
    void withdraw(@PathVariable UUID org, @PathVariable UUID id) {
        var branches = access.branches(org, CARE_MANAGE);
        db.sql("update therapy_package set active = false where id = :id and org_id = :org and branch_id in (:branches)")
                .param("id", id).param("org", org).param("branches", branches).update();
    }

    @GetMapping("/therapy/{org}/therapists")
    List<Map<String, Object>> therapists(@PathVariable UUID org) {
        access.branches(org, CARE_DESK);
        return db.sql("""
                        select distinct u.id "userId", u.display_name "name", w.discipline
                        from care_worker w join app_user u on u.id = w.user_id join membership m on m.user_id = u.id
                        where w.status = 'VERIFIED' and m.org_id = ? and m.status = 'ACTIVE' and m.role in ('THERAPIST','CARE_WORKER')
                        order by 2""").param(org).query().listOfRows();
    }

    // ---- enrolments (desk: no clinical content)

    @GetMapping("/therapy/{org}/enrolments")
    List<Map<String, Object>> enrolments(@PathVariable UUID org) {
        var branches = access.branches(org, CARE_DESK);
        var list = db.sql("""
                        select e.id, p.full_name "patient", k.name "package", k.discipline, e.status, e.price_minor "priceMinor",
                               e.paid_at "paidAt", e.expires_at "expiresAt", u.display_name "therapist",
                               (select coalesce(sum(delta), 0) from credit_ledger l where l.enrolment_id = e.id) "credits"
                        from enrolment e join patient p on p.id = e.patient_id join therapy_package k on k.id = e.package_id
                        left join app_user u on u.id = e.therapist_user_id
                        where e.org_id = :org and e.branch_id in (:branches) order by e.created_at desc limit 100""")
                .param("org", org).param("branches", branches).query().listOfRows();
        list.forEach(e -> {
            e.put("sessions", therapy.sessions((UUID) e.get("id"), false));
            e.put("refunds", therapy.refunds((UUID) e.get("id")));
        });
        return list;
    }

    private Map<String, Object> enrolment(UUID id) {
        return db.sql("select * from enrolment where id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(ApiException::forbidden);
    }

    private Map<String, Object> desk(UUID id, Permission permission) {
        var e = enrolment(id);
        access.require((UUID) e.get("org_id"), (UUID) e.get("branch_id"), permission);
        return e;
    }

    @PostMapping("/enrolments/{id}/payment")
    @Transactional
    void paid(@PathVariable UUID id, @Valid @RequestBody Payment pay) {
        var e = desk(id, CARE_DESK);
        UUID me = CurrentUser.get().userId();
        int days = (Integer) e.get("validity_days");
        if (db.sql("""
                        update enrolment set status = 'ACTIVE', paid_at = now(), expires_at = ?, payment_method = ?, payment_reference = ?
                        where id = ? and status = 'REQUESTED'""")
                .params(Timestamp.from(Instant.now().plus(days, ChronoUnit.DAYS)), pay.method(), pay.reference(), id).update() == 0) {
            throw ApiException.conflict("NOT_WAITING", "This enrolment is not waiting for payment.", "Refresh the list.");
        }
        therapy.ledger(id, (Integer) e.get("sessions"), "PURCHASE", null, me);
        audit.success(me, "PACKAGE_PAYMENT_RECORDED", "ENROLMENT", id, null, (UUID) e.get("org_id"));
        clinicians.tell((UUID) e.get("patient_id"), "Your therapy package is active.");
    }

    @PostMapping("/enrolments/{id}/therapist")
    @Transactional
    void assign(@PathVariable UUID id, @Valid @RequestBody Assign a) {
        var e = desk(id, CARE_DESK);
        String discipline = db.sql("select discipline from therapy_package where id = ?").param(e.get("package_id")).query(String.class).single();
        if (!access.qualified((UUID) e.get("org_id"), a.userId(), discipline)) {
            throw ApiException.conflict("NOT_QUALIFIED", "That person has no checked credential for this therapy.", "Choose another therapist.");
        }
        db.sql("update enrolment set therapist_user_id = ? where id = ?").params(a.userId(), id).update();
        audit.success(CurrentUser.get().userId(), "THERAPIST_ASSIGNED", "ENROLMENT", id, a.userId(), (UUID) e.get("org_id"));
        notifications.send(a.userId(), "A therapy patient was assigned to you.", "/care-work");
    }

    /** Booking uses one credit at once; the enrolment row is locked so two bookings cannot spend the same one. */
    @PostMapping("/enrolments/{id}/sessions")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void book(@PathVariable UUID id, @Valid @RequestBody Session s) {
        desk(id, CARE_DESK);
        var e = db.sql("select * from enrolment where id = ? for update").param(id).query().singleRow();
        UUID therapist = (UUID) e.get("therapist_user_id");
        Instant expires = e.get("expires_at") == null ? null : ((Timestamp) e.get("expires_at")).toInstant();
        if (!e.get("status").equals("ACTIVE") || therapist == null) {
            throw ApiException.conflict("NOT_READY", "Record the payment and assign a therapist first.", "Complete those steps.");
        }
        String discipline = db.sql("select discipline from therapy_package where id = ?").param(e.get("package_id")).query(String.class).single();
        if (!access.qualified((UUID) e.get("org_id"), therapist, discipline)) {
            throw ApiException.conflict("NOT_QUALIFIED", "The therapist's credential is no longer checked.", "Assign another therapist.");
        }
        if (s.startsAt().isBefore(Instant.now()) || s.startsAt().isAfter(expires)) {
            throw ApiException.badRequest("BAD_TIME", "Choose a future time before the package expires.");
        }
        if (s.mode().equals("HOME") && (s.address() == null || s.address().isBlank())) {
            throw ApiException.badRequest("ADDRESS_NEEDED", "A home session needs an address.");
        }
        if (therapy.balance(id) < 1) {
            throw ApiException.conflict("NO_CREDITS", "No sessions are left in this package.", "Buy another package.");
        }
        UUID session = UUID.randomUUID();
        try {
            db.sql("""
                            insert into therapy_session(id, enrolment_id, patient_id, therapist_user_id, starts_at, ends_at, mode, address)
                            values (?,?,?,?,?,?,?,?)""")
                    .params(session, id, e.get("patient_id"), therapist, Timestamp.from(s.startsAt()),
                            Timestamp.from(s.startsAt().plus(s.minutes(), ChronoUnit.MINUTES)), s.mode(),
                            s.mode().equals("HOME") ? crypto.encrypt(s.address().trim().getBytes(StandardCharsets.UTF_8)) : null)
                    .update();
        } catch (DataIntegrityViolationException ex) {
            throw ApiException.conflict("TIME_TAKEN", "The therapist or patient already has a session then.", "Choose another time.");
        }
        therapy.ledger(id, -1, "SESSION", session, CurrentUser.get().userId());
        clinicians.tell((UUID) e.get("patient_id"), "A therapy session was booked.");
    }

    @PostMapping("/therapy-sessions/{sessionId}/cancel")
    @Transactional
    void cancel(@PathVariable UUID sessionId) {
        UUID id = db.sql("select enrolment_id from therapy_session where id = ?").param(sessionId).query(UUID.class).optional()
                .orElseThrow(ApiException::forbidden);
        var e = desk(id, CARE_DESK);
        therapy.cancel(id, sessionId, true);
        clinicians.tell((UUID) e.get("patient_id"), "A therapy session was cancelled by the centre. The session is back in your package.");
    }

    @PostMapping("/enrolments/{id}/refund-requests")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void requestRefund(@PathVariable UUID id, @Valid @RequestBody Therapy.Refund r) {
        desk(id, CARE_DESK);
        therapy.requestRefund(id, r);
    }

    /** Approval is for administrators, and records a refund made outside this system. */
    @PostMapping("/package-refunds/{refundId}/decision")
    @Transactional
    void refund(@PathVariable UUID refundId, @Valid @RequestBody Decision d) {
        var r = db.sql("select enrolment_id, sessions from package_refund where id = ? and status = 'REQUESTED' for update")
                .param(refundId).query().listOfRows().stream().findFirst().orElseThrow(ApiException::forbidden);
        UUID id = (UUID) r.get("enrolment_id");
        var e = desk(id, CARE_MANAGE);
        UUID me = CurrentUser.get().userId();
        db.sql("select id from enrolment where id = ? for update").param(id).query().singleRow();
        if (d.approve()) {
            int n = (Integer) r.get("sessions");
            if (therapy.balance(id) < n) {
                throw ApiException.conflict("NO_CREDITS", "Those sessions have since been used.", "Reject this request.");
            }
            if (d.reference() == null || d.reference().isBlank()) {
                throw ApiException.badRequest("REFERENCE_NEEDED", "Enter the reference of the refund you paid.");
            }
            therapy.ledger(id, -n, "REFUND", null, me);
        }
        db.sql("update package_refund set status = ?, decided_by = ?, reference = ? where id = ?")
                .params(d.approve() ? "REFUNDED" : "REJECTED", me, d.reference(), refundId).update();
        audit.success(me, d.approve() ? "PACKAGE_REFUNDED" : "PACKAGE_REFUND_REJECTED", "ENROLMENT", id, null, (UUID) e.get("org_id"));
        clinicians.tell((UUID) e.get("patient_id"), d.approve() ? "A package refund was recorded." : "A package refund was not approved.");
    }

    // ---- the assigned therapist

    private Map<String, Object> mine(UUID id) {
        var e = enrolment(id);
        UUID me = CurrentUser.get().userId();
        access.require((UUID) e.get("org_id"), (UUID) e.get("branch_id"), CARE_WORK);
        String discipline = db.sql("select discipline from therapy_package where id = ?").param(e.get("package_id")).query(String.class).single();
        if (!me.equals(e.get("therapist_user_id")) || !access.qualified((UUID) e.get("org_id"), me, discipline)
                || !e.get("status").equals("ACTIVE")) {
            audit.denied(me, "THERAPY_RECORD", "ENROLMENT", id, null, (UUID) e.get("org_id"));
            throw ApiException.forbidden();
        }
        return e;
    }

    @GetMapping("/care-work/enrolments")
    List<Map<String, Object>> caseload() {
        UUID me = CurrentUser.get().userId();
        var ids = db.sql("select id from enrolment where therapist_user_id = ? and status = 'ACTIVE' order by created_at desc")
                .param(me).query(UUID.class).list();
        return ids.stream().map(id -> {
            var e = mine(id);
            var row = db.sql("""
                            select e.id, p.full_name "patient", p.date_of_birth "dateOfBirth", k.name "package", k.discipline, e.referral
                            from enrolment e join patient p on p.id = e.patient_id join therapy_package k on k.id = e.package_id
                            where e.id = ?""").param(id).query().singleRow();
            row.putAll(therapy.record(id));
            row.put("homeAddresses", db.sql("select id, address from therapy_session where enrolment_id = ? and status = 'BOOKED' and mode = 'HOME'")
                    .param(id).query((rs, i) -> Map.of("sessionId", rs.getObject(1, UUID.class),
                            "address", new String(crypto.decrypt(rs.getBytes(2)), StandardCharsets.UTF_8))).list());
            audit.success(me, "THERAPY_RECORD_VIEWED", "ENROLMENT", id, null, (UUID) e.get("org_id"));
            return row;
        }).toList();
    }

    @PostMapping("/care-work/enrolments/{id}/plan")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void plan(@PathVariable UUID id, @Valid @RequestBody Plan p) {
        mine(id);
        db.sql("select id from enrolment where id = ? for update").param(id).query().singleRow();
        db.sql("""
                        insert into care_plan_version(enrolment_id, version, assessment, precautions, goals, author_user_id)
                        select ?, coalesce(max(version), 0) + 1, ?, ?, ?, ? from care_plan_version where enrolment_id = ?""")
                .params(id, p.assessment().trim(), p.precautions(), p.goals().trim(), CurrentUser.get().userId(), id).update();
    }

    @PostMapping("/care-work/sessions/{sessionId}/result")
    @Transactional
    void result(@PathVariable UUID sessionId, @Valid @RequestBody Result r) {
        UUID id = db.sql("select enrolment_id from therapy_session where id = ?").param(sessionId).query(UUID.class).optional()
                .orElseThrow(ApiException::forbidden);
        mine(id);
        if (db.sql("update therapy_session set status = ? where id = ? and status = 'BOOKED' and starts_at <= now()")
                .params(r.status(), sessionId).update() == 0) {
            throw ApiException.conflict("NOT_DUE", "Only a booked session that has started can be closed.", "Check the time.");
        }
        db.sql("insert into session_note(id, session_id, note, author_user_id) values (?,?,?,?)")
                .params(UUID.randomUUID(), sessionId, r.note().trim(), CurrentUser.get().userId()).update();
    }

    @PostMapping("/care-work/enrolments/{id}/scores")
    @ResponseStatus(HttpStatus.CREATED)
    void score(@PathVariable UUID id, @Valid @RequestBody Score s) {
        mine(id);
        db.sql("insert into outcome_score(id, enrolment_id, measure, score, author_user_id) values (?,?,?,?,?)")
                .params(UUID.randomUUID(), id, s.measure().trim(), s.score(), CurrentUser.get().userId()).update();
    }

    @PostMapping("/care-work/enrolments/{id}/exercises")
    @ResponseStatus(HttpStatus.CREATED)
    void exercise(@PathVariable UUID id, @Valid @RequestBody Exercise x) {
        var e = mine(id);
        if (db.sql("select count(*) from care_plan_version where enrolment_id = ?").param(id).query(Integer.class).single() == 0) {
            throw ApiException.conflict("NO_PLAN", "Write the care plan first.", "Record the assessment and goals.");
        }
        db.sql("insert into exercise(id, enrolment_id, title, instructions, per_day, prescribed_by) values (?,?,?,?,?,?)")
                .params(UUID.randomUUID(), id, x.title().trim(), x.instructions().trim(), x.perDay(), CurrentUser.get().userId()).update();
        clinicians.tell((UUID) e.get("patient_id"), "Your therapist updated your home exercises.");
    }

    @PostMapping("/care-work/exercises/{exerciseId}/stop")
    void stop(@PathVariable UUID exerciseId) {
        UUID id = db.sql("select enrolment_id from exercise where id = ?").param(exerciseId).query(UUID.class).optional()
                .orElseThrow(ApiException::forbidden);
        mine(id);
        db.sql("update exercise set stopped_at = now() where id = ? and stopped_at is null").param(exerciseId).update();
    }
}
