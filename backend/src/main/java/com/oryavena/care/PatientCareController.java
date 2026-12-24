package com.oryavena.care;

import com.oryavena.common.ApiException;
import com.oryavena.notification.Notifications;
import com.oryavena.patient.PatientAccess;
import com.oryavena.patient.Scope;
import com.oryavena.security.CurrentUser;
import com.oryavena.security.Crypto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

/** Patients and families: find therapy and home care, join packages, do exercises, request visits. */
@RestController
@RequestMapping("/api/v1")
public class PatientCareController {
    record Join(@NotNull UUID packageId, @Size(max = 500) String referral) {
    }
    record Log(@Min(0) @Max(10) int pain, @Size(max = 300) String note) {
    }
    record Visit(@NotNull UUID serviceId, @NotBlank @Size(max = 500) String address,
                 @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat, @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng,
                 @NotNull Instant wantedAt, @Size(max = 500) String note, @NotNull @AssertTrue Boolean consent) {
    }

    private final JdbcClient db;
    private final PatientAccess patients;
    private final Therapy therapy;
    private final Crypto crypto;
    private final Notifications notifications;

    public PatientCareController(JdbcClient db, PatientAccess patients, Therapy therapy, Crypto crypto, Notifications notifications) {
        this.db = db;
        this.patients = patients;
        this.therapy = therapy;
        this.crypto = crypto;
        this.notifications = notifications;
    }

    @GetMapping("/care/packages")
    List<Map<String, Object>> packages(@RequestParam(required = false) String city) {
        return db.sql("""
                        select p.id, p.name, p.discipline, p.sessions, p.validity_days "validityDays", p.price_minor "priceMinor",
                               p.cancel_hours "cancelHours", o.name "provider", b.city
                        from therapy_package p join organization o on o.id = p.org_id join branch b on b.id = p.branch_id
                        where p.active and o.status = 'ACTIVE' and b.active and (cast(:city as text) is null or lower(b.city) = lower(:city))
                        order by o.name, p.name limit 100""")
                .param("city", city == null || city.isBlank() ? null : city.trim()).query().listOfRows();
    }

    @GetMapping("/care/home-services")
    List<Map<String, Object>> homeServices(@RequestParam double lat, @RequestParam double lng) {
        return db.sql("""
                        select s.id, s.name, s.kind, s.fee_minor "feeMinor", s.radius_km "radiusKm", s.base_lat, s.base_lng, o.name "provider"
                        from home_service s join organization o on o.id = s.org_id where s.active and o.status = 'ACTIVE'""")
                .query().listOfRows().stream().filter(s -> {
                    double km = CareAccess.km(lat, lng, (Double) s.remove("base_lat"), (Double) s.remove("base_lng"));
                    s.put("km", Math.round(km * 10) / 10.0);
                    return km <= (Integer) s.get("radiusKm");
                }).toList();
    }

    // ---- therapy

    @PostMapping("/patients/{pid}/therapy")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void join(@PathVariable UUID pid, @Valid @RequestBody Join j) {
        patients.write(pid, Scope.APPOINTMENTS);
        var k = db.sql("""
                        select p.* from therapy_package p join organization o on o.id = p.org_id
                        where p.id = ? and p.active and o.status = 'ACTIVE'""").param(j.packageId()).query().listOfRows()
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Package"));
        db.sql("""
                        insert into enrolment(id, package_id, patient_id, org_id, branch_id, referral, sessions, price_minor, cancel_hours, validity_days, created_by)
                        values (?,?,?,?,?,?,?,?,?,?,?)""")
                .params(UUID.randomUUID(), j.packageId(), pid, k.get("org_id"), k.get("branch_id"), j.referral(), k.get("sessions"),
                        k.get("price_minor"), k.get("cancel_hours"), k.get("validity_days"), CurrentUser.get().userId()).update();
    }

    /** Mental health content is withheld from delegates. */
    @GetMapping("/patients/{pid}/therapy")
    List<Map<String, Object>> mine(@PathVariable UUID pid) {
        var a = patients.read(pid, Scope.HEALTH);
        var list = db.sql("""
                        select e.id, k.name "package", k.discipline, o.name "provider", e.status, e.price_minor "priceMinor",
                               e.expires_at "expiresAt", e.cancel_hours "cancelHours", u.display_name "therapist",
                               (select coalesce(sum(delta), 0) from credit_ledger l where l.enrolment_id = e.id) "credits"
                        from enrolment e join therapy_package k on k.id = e.package_id join organization o on o.id = e.org_id
                        left join app_user u on u.id = e.therapist_user_id
                        where e.patient_id = ? order by e.created_at desc""").param(pid).query().listOfRows();
        if (!a.seesConfidential()) {
            list.removeIf(e -> e.get("discipline").equals("MENTAL_HEALTH"));
        }
        list.forEach(e -> {
            e.putAll(therapy.record((UUID) e.get("id")));
            e.put("refunds", therapy.refunds((UUID) e.get("id")));
        });
        return list;
    }

    private void owns(UUID pid, UUID enrolmentId) {
        var a = patients.write(pid, Scope.APPOINTMENTS);
        String discipline = db.sql("""
                        select k.discipline from enrolment e join therapy_package k on k.id = e.package_id
                        where e.id = ? and e.patient_id = ?""").params(enrolmentId, pid).query(String.class).optional()
                .orElseThrow(ApiException::forbidden);
        if (discipline.equals("MENTAL_HEALTH") && !a.seesConfidential()) {
            throw ApiException.forbidden();
        }
    }

    @PostMapping("/patients/{pid}/therapy/{id}/sessions/{sessionId}/cancel")
    @Transactional
    Map<String, Object> cancelSession(@PathVariable UUID pid, @PathVariable UUID id, @PathVariable UUID sessionId) {
        owns(pid, id);
        return Map.of("creditReturned", therapy.cancel(id, sessionId, false));
    }

    @PostMapping("/patients/{pid}/therapy/{id}/refund-requests")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void refund(@PathVariable UUID pid, @PathVariable UUID id, @Valid @RequestBody Therapy.Refund r) {
        owns(pid, id);
        therapy.requestRefund(id, r);
    }

    @PostMapping("/patients/{pid}/exercises/{exerciseId}/log")
    @Transactional
    void log(@PathVariable UUID pid, @PathVariable UUID exerciseId, @Valid @RequestBody Log l) {
        UUID id = db.sql("select enrolment_id from exercise where id = ? and stopped_at is null").param(exerciseId)
                .query(UUID.class).optional().orElseThrow(ApiException::forbidden);
        owns(pid, id);
        db.sql("""
                        insert into exercise_log(id, exercise_id, done_on, pain, note, logged_by) values (?,?,?,?,?,?)
                        on conflict (exercise_id, done_on) do update set pain = excluded.pain, note = excluded.note, logged_by = excluded.logged_by""")
                .params(UUID.randomUUID(), exerciseId, LocalDate.now(ZoneId.of("Asia/Kolkata")), l.pain(), l.note(),
                        CurrentUser.get().userId()).update();
    }

    // ---- home visits

    @PostMapping("/patients/{pid}/home-visits")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void request(@PathVariable UUID pid, @Valid @RequestBody Visit v) {
        patients.write(pid, Scope.APPOINTMENTS);
        var s = db.sql("""
                        select s.* from home_service s join organization o on o.id = s.org_id
                        where s.id = ? and s.active and o.status = 'ACTIVE'""").param(v.serviceId()).query().listOfRows()
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Service"));
        if (CareAccess.km(v.lat(), v.lng(), (Double) s.get("base_lat"), (Double) s.get("base_lng")) > (Integer) s.get("radius_km")) {
            throw ApiException.badRequest("OUT_OF_AREA", "That address is outside the area this provider visits.");
        }
        if (v.wantedAt().isBefore(Instant.now())) {
            throw ApiException.badRequest("BAD_TIME", "Choose a future time.");
        }
        db.sql("""
                        insert into home_visit(id, service_id, patient_id, org_id, branch_id, address, wanted_at, note, consent_at, code, fee_minor, created_by)
                        values (?,?,?,?,?,?,?,?,now(),?,?,?)""")
                .params(UUID.randomUUID(), v.serviceId(), pid, s.get("org_id"), s.get("branch_id"),
                        crypto.encrypt(v.address().trim().getBytes(StandardCharsets.UTF_8)), Timestamp.from(v.wantedAt()), v.note(),
                        Crypto.sixDigitCode(), s.get("fee_minor"), CurrentUser.get().userId()).update();
        db.sql("""
                        select distinct user_id from membership where org_id = ? and status = 'ACTIVE' and role in ('ORG_ADMIN','BRANCH_ADMIN','RECEPTIONIST')
                          and (branch_id is null or branch_id = ?)""").params(s.get("org_id"), s.get("branch_id")).query(UUID.class).list()
                .forEach(u -> notifications.send(u, "A new home visit request is waiting.", "/care-desk"));
    }

    @GetMapping("/patients/{pid}/home-visits")
    List<Map<String, Object>> visits(@PathVariable UUID pid) {
        patients.read(pid, Scope.APPOINTMENTS);
        return db.sql("""
                        select v.id, s.name "service", o.name "provider", v.wanted_at "wantedAt", v.status, v.fee_minor "feeMinor", v.paid_at "paidAt",
                               u.display_name "worker", case when v.status in ('REQUESTED','ASSIGNED') then v.code end "code",
                               v.checked_in_at "checkedInAt", v.checked_out_at "checkedOutAt", v.decline_reason "declineReason"
                        from home_visit v join home_service s on s.id = v.service_id join organization o on o.id = v.org_id
                        left join app_user u on u.id = v.worker_user_id where v.patient_id = ? order by v.wanted_at desc""")
                .param(pid).query().listOfRows();
    }

    @PostMapping("/patients/{pid}/home-visits/{id}/cancel")
    void cancelVisit(@PathVariable UUID pid, @PathVariable UUID id) {
        patients.write(pid, Scope.APPOINTMENTS);
        if (db.sql("update home_visit set status = 'CANCELLED' where id = ? and patient_id = ? and status in ('REQUESTED','ASSIGNED')")
                .params(id, pid).update() == 0) {
            throw ApiException.conflict("WRONG_STATE", "That visit cannot be cancelled now.", "Call the provider.");
        }
    }
}
