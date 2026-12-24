package com.oryavena.hospital;

import com.oryavena.audit.AuditService;
import com.oryavena.clinical.Clinicians;
import com.oryavena.common.ApiException;
import com.oryavena.notification.Notifications;
import com.oryavena.security.CurrentUser;
import com.oryavena.tenancy.AccessPolicy;
import com.oryavena.tenancy.Permission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/**
 * The inpatient chart. Open to the attending doctor, the surgeon and anaesthetist of this stay, and assigned nurses.
 * It records what people did; it does not check doses or interactions and is not barcode medication verification.
 */
@RestController
@RequestMapping("/api/v1/chart/{admissionId}")
public class ChartController {
    private static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");
    /** Placeholder; a hospital's own policy decides. */
    private static final int ESCALATION_REMINDER_MINUTES = 15;

    record Vitals(Integer bpSystolic, Integer bpDiastolic, Integer pulse, BigDecimal temperatureC, Integer respiratoryRate,
                  Integer spo2, @Size(max = 500) String note) {
    }
    record Limit(@NotNull @Pattern(regexp = "bp_systolic|bp_diastolic|pulse|temperature_c|respiratory_rate|spo2") String measure,
                 BigDecimal low, BigDecimal high) {
    }
    record Note(@NotNull @Pattern(regexp = "NURSING|PROGRESS|DIET|RECOVERY") String kind, @NotBlank @Size(max = 4000) String body) {
    }
    record Task(@NotBlank @Size(max = 200) String title, @NotNull Instant dueAt) {
    }
    record Outcome(@NotNull @Pattern(regexp = "DONE|SKIPPED") String status, @Size(max = 500) String note) {
    }
    record Handover(@NotBlank @Size(max = 1000) String situation, @Size(max = 1000) String background,
                    @Size(max = 1000) String assessment, @NotBlank @Size(max = 1000) String recommendation) {
    }
    record Text(@NotBlank @Size(max = 500) String text) {
    }
    record Order(@NotBlank @Size(max = 200) String medicine, @NotBlank @Size(max = 80) String dose, @NotBlank @Size(max = 40) String route,
                 @Size(max = 12) List<@Pattern(regexp = "([01]\\d|2[0-3]):[0-5]\\d") String> times, Boolean asNeeded,
                 @Size(max = 300) String instructions) {
    }
    record Dose(Instant dueAt, @NotNull @Pattern(regexp = "GIVEN|HELD|REFUSED") String status, @Size(max = 500) String note) {
    }
    record Consent(@NotBlank @Size(max = 120) String givenBy, @NotBlank @Size(max = 60) String relation) {
    }
    record Checklist(Boolean identity, Boolean site, Boolean fasting, Boolean allergies) {
    }
    record Start(@Size(max = 500) String emergencyReason) {
    }
    record Record(@NotNull @Pattern(regexp = "ANAESTHESIA|SURGICAL") String kind, @NotBlank @Size(max = 8000) String body) {
    }

    private record Actor(UUID userId, boolean nurse, UUID practitionerId, UUID attendingId, String status, UUID facilityId) {
        boolean attending() {
            return attendingId.equals(practitionerId);
        }
    }

    private final JdbcClient db;
    private final AccessPolicy policy;
    private final Clinicians clinicians;
    private final Notifications notifications;
    private final AuditService audit;

    public ChartController(JdbcClient db, AccessPolicy policy, Clinicians clinicians, Notifications notifications, AuditService audit) {
        this.db = db;
        this.policy = policy;
        this.clinicians = clinicians;
        this.notifications = notifications;
        this.audit = audit;
    }

    private Actor actor(UUID admissionId) {
        UUID me = CurrentUser.get().userId();
        var a = db.sql("""
                        select x.status, x.attending_id, x.facility_id, f.org_id, f.branch_id from admission x
                        join facility f on f.id = x.facility_id where x.id = ?""").param(admissionId).query().listOfRows().stream()
                .findFirst().orElseThrow(ApiException::forbidden);
        String status = (String) a.get("status");
        UUID attending = (UUID) a.get("attending_id"), facility = (UUID) a.get("facility_id");
        boolean assigned = db.sql("select count(*) from care_team where admission_id = ? and user_id = ?").params(admissionId, me)
                .query(Integer.class).single() > 0;
        if (assigned) {
            var grants = policy.require((UUID) a.get("org_id"), Permission.WARD_CARE);
            if (grants.stream().noneMatch(g -> g.branchId() == null || g.branchId().equals(a.get("branch_id")))) {
                throw ApiException.forbidden();
            }
            return new Actor(me, true, null, attending, status, facility);
        }
        var c = clinicians.require();
        if (!c.practitionerId().equals(attending) && db.sql("""
                        select count(*) from procedure_case where admission_id = ? and status <> 'CANCELLED'
                          and ? in (surgeon_id, anaesthetist_id)""").params(admissionId, c.practitionerId())
                .query(Integer.class).single() == 0) {
            audit.denied(me, "CHART_ACCESS", "ADMISSION", admissionId, null, null);
            throw ApiException.forbidden();
        }
        return new Actor(me, false, c.practitionerId(), attending, status, facility);
    }

    private Actor admitted(UUID admissionId) {
        Actor a = actor(admissionId);
        if (!a.status().equals("ADMITTED")) {
            throw ApiException.conflict("NOT_ADMITTED", "The patient is not admitted.", "The chart is read-only.");
        }
        return a;
    }

    private static void nurseOnly(Actor a) {
        if (!a.nurse()) {
            throw ApiException.forbidden();
        }
    }

    private static void doctorOnly(Actor a) {
        if (a.nurse()) {
            throw ApiException.forbidden();
        }
    }

    private void tellDoctor(UUID practitionerId, String message) {
        db.sql("select user_id from practitioner where id = ?").param(practitionerId).query(UUID.class).list()
                .forEach(u -> notifications.send(u, message, "/inpatients"));
    }

    private List<Map<String, Object>> rows(String sql, UUID admissionId) {
        return db.sql(sql).param(admissionId).query().listOfRows();
    }

    @GetMapping
    Map<String, Object> chart(@PathVariable UUID admissionId) {
        Actor a = actor(admissionId);
        var out = new LinkedHashMap<String, Object>(db.sql("""
                        select p.full_name "patient", p.date_of_birth "dateOfBirth", x.status, x.reason
                        from admission x join patient p on p.id = x.patient_id where x.id = ?""").param(admissionId).query().singleRow());
        out.put("nurse", a.nurse());
        out.put("attending", a.attending());
        out.put("allergies", db.sql("""
                        select v.title from admission x join health_entry h on h.patient_id = x.patient_id
                        join health_entry_version v on v.entry_id = h.id and v.version = h.current_version
                        where x.id = ? and h.type in ('ALLERGY','ADVERSE_REACTION') and v.status = 'ACTIVE' and not h.confidential""")
                .param(admissionId).query(String.class).list());
        out.put("limits", rows("select measure, low, high from vital_limit where admission_id = ? order by measure", admissionId));
        out.put("vitals", rows("""
                select v.at, u.display_name "by", v.bp_systolic, v.bp_diastolic, v.pulse, v.temperature_c, v.respiratory_rate, v.spo2, v.note
                from vital_observation v join app_user u on u.id = v.recorded_by where v.admission_id = ? order by v.at desc limit 50""",
                admissionId));
        out.put("notes", rows("""
                select n.id, n.kind, n.body, n.at, u.display_name "by" from inpatient_note n join app_user u on u.id = n.author_id
                where n.admission_id = ? order by n.at desc limit 100""", admissionId));
        out.put("tasks", rows("""
                select id, title, due_at "dueAt", status, outcome_note "note", status = 'OPEN' and due_at < now() "overdue"
                from care_task where admission_id = ? order by (status <> 'OPEN'), due_at limit 100""", admissionId));
        out.put("handovers", rows("""
                select h.id, h.situation, h.background, h.assessment, h.recommendation, h.at, u.display_name "from",
                       k.display_name "acknowledgedBy", h.from_user = '%s' "mine"
                from handover h join app_user u on u.id = h.from_user left join app_user k on k.id = h.acknowledged_by
                where h.admission_id = ? order by h.at desc limit 20""".formatted(a.userId()), admissionId));
        out.put("escalations", rows("""
                select e.id, e.reason, e.at, u.display_name "by", e.response, e.acknowledged_at "acknowledgedAt"
                from escalation e join app_user u on u.id = e.raised_by where e.admission_id = ? order by e.at desc limit 20""", admissionId));
        var orders = rows("""
                select id, medicine, dose, route, as_needed "asNeeded", instructions, ordered_at "orderedAt", stopped_at "stoppedAt",
                       stop_reason "stopReason", array_to_string(times, ',') "times" from med_order where admission_id = ?
                order by (stopped_at is not null), ordered_at""", admissionId);
        for (var o : orders) {
            var given = db.sql("""
                            select m.due_at "dueAt", m.status, m.note, m.at, u.display_name "by" from med_administration m
                            join app_user u on u.id = m.recorded_by where m.order_id = ? order by m.at desc limit 60""")
                    .param(o.get("id")).query().listOfRows();
            o.put("history", given);
            o.put("dueToday", dueToday(o, given));
        }
        out.put("medicines", orders);
        var cases = rows("""
                select c.id, c.name, c.starts_at "startsAt", c.ends_at "endsAt", c.status, c.status_reason "reason", t.name "theatre",
                       s.display_name "surgeon", an.display_name "anaesthetist", c.consent_by "consentBy",
                       c.consent_relation "consentRelation", c.identity_checked "identity", c.site_checked "site",
                       c.fasting_checked "fasting", c.allergies_checked "allergies", c.surgeon_id "surgeonId",
                       c.anaesthetist_id "anaesthetistId", c.emergency_reason "emergencyReason"
                from procedure_case c join theatre t on t.id = c.theatre_id join practitioner s on s.id = c.surgeon_id
                left join practitioner an on an.id = c.anaesthetist_id where c.admission_id = ? order by c.starts_at""", admissionId);
        for (var c : cases) {
            c.put("isSurgeon", c.remove("surgeonId").equals(a.practitionerId()));
            c.put("isAnaesthetist", Objects.equals(c.remove("anaesthetistId"), a.practitionerId()) && !a.nurse());
            c.put("records", db.sql("""
                            select r.kind, r.body, r.at, u.display_name "by" from procedure_record r join app_user u on u.id = r.author_id
                            where r.case_id = ? order by r.at""").param(c.get("id")).query().listOfRows());
        }
        out.put("procedures", cases);
        audit.success(a.userId(), "CHART_VIEWED", "ADMISSION", admissionId, null, null);
        return out;
    }

    /** Unrecorded doses from yesterday and today (so a missed one does not vanish at midnight), after the order was written. */
    private static List<Map<String, Object>> dueToday(Map<String, Object> order, List<Map<String, Object>> given) {
        String times = (String) order.get("times");
        if (order.get("stoppedAt") != null || times.isEmpty()) {
            return List.of();
        }
        Instant ordered = ((Timestamp) order.get("orderedAt")).toInstant();
        Set<Instant> done = new HashSet<>();
        given.forEach(g -> {
            if (g.get("dueAt") != null) done.add(((Timestamp) g.get("dueAt")).toInstant());
        });
        List<Map<String, Object>> due = new ArrayList<>();
        LocalDate today = LocalDate.now(ZONE);
        for (LocalDate day : List.of(today.minusDays(1), today)) {
            for (String t : times.split(",")) {
                Instant at = day.atTime(LocalTime.parse(t)).atZone(ZONE).toInstant();
                if (at.isAfter(ordered) && !done.contains(at)) {
                    due.add(Map.of("dueAt", at, "overdue", at.isBefore(Instant.now())));
                }
            }
        }
        return due;
    }

    @PostMapping("/vitals")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void vitals(@PathVariable UUID admissionId, @RequestBody Vitals v) {
        Actor a = admitted(admissionId);
        var values = new LinkedHashMap<String, Number>();
        values.put("bp_systolic", v.bpSystolic());
        values.put("bp_diastolic", v.bpDiastolic());
        values.put("pulse", v.pulse());
        values.put("temperature_c", v.temperatureC());
        values.put("respiratory_rate", v.respiratoryRate());
        values.put("spo2", v.spo2());
        if (values.values().stream().allMatch(Objects::isNull)) {
            throw ApiException.badRequest("EMPTY", "Enter at least one measurement.");
        }
        try {
            db.sql("""
                            insert into vital_observation(id, admission_id, recorded_by, bp_systolic, bp_diastolic, pulse, temperature_c,
                              respiratory_rate, spo2, note) values (?,?,?,?,?,?,?,?,?,?)""")
                    .params(UUID.randomUUID(), admissionId, a.userId(), v.bpSystolic(), v.bpDiastolic(), v.pulse(), v.temperatureC(),
                            v.respiratoryRate(), v.spo2(), v.note()).update();
        } catch (org.springframework.dao.DataIntegrityViolationException e) {
            throw ApiException.badRequest("RANGE", "A measurement is outside what can be recorded. Check it.");
        }
        boolean outside = rows("select measure, low, high from vital_limit where admission_id = ?", admissionId).stream().anyMatch(l -> {
            Number n = values.get((String) l.get("measure"));
            if (n == null) return false;
            BigDecimal x = new BigDecimal(n.toString()), low = (BigDecimal) l.get("low"), high = (BigDecimal) l.get("high");
            return (low != null && x.compareTo(low) < 0) || (high != null && x.compareTo(high) > 0);
        });
        if (outside) {
            tellDoctor(a.attendingId(), "An observation is outside the limits you set for an inpatient");
        }
    }

    @PutMapping("/limits")
    void limit(@PathVariable UUID admissionId, @Valid @RequestBody Limit l) {
        Actor a = admitted(admissionId);
        doctorOnly(a);
        db.sql("""
                        insert into vital_limit(admission_id, measure, low, high, set_by) values (?,?,?,?,?)
                        on conflict (admission_id, measure) do update set low = excluded.low, high = excluded.high, set_by = excluded.set_by""")
                .params(admissionId, l.measure(), l.low(), l.high(), a.userId()).update();
        audit.success(a.userId(), "VITAL_LIMIT_SET", "ADMISSION", admissionId, null, null);
    }

    @PostMapping("/notes")
    @ResponseStatus(HttpStatus.CREATED)
    void note(@PathVariable UUID admissionId, @Valid @RequestBody Note n) {
        Actor a = admitted(admissionId);
        if ((n.kind().equals("PROGRESS") && a.nurse()) || (n.kind().equals("NURSING") && !a.nurse())) {
            throw ApiException.forbidden();
        }
        db.sql("insert into inpatient_note(id, admission_id, kind, body, author_id) values (?,?,?,?,?)")
                .params(UUID.randomUUID(), admissionId, n.kind(), n.body().trim(), a.userId()).update();
    }

    @PostMapping("/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    void task(@PathVariable UUID admissionId, @Valid @RequestBody Task t) {
        Actor a = admitted(admissionId);
        db.sql("insert into care_task(id, admission_id, title, due_at, created_by) values (?,?,?,?,?)")
                .params(UUID.randomUUID(), admissionId, t.title().trim(), Timestamp.from(t.dueAt()), a.userId()).update();
    }

    @PostMapping("/tasks/{id}")
    void finish(@PathVariable UUID admissionId, @PathVariable UUID id, @Valid @RequestBody Outcome o) {
        Actor a = admitted(admissionId);
        if (o.status().equals("SKIPPED") && (o.note() == null || o.note().isBlank())) {
            throw ApiException.badRequest("REASON_REQUIRED", "Say why it was not done.");
        }
        if (db.sql("""
                        update care_task set status = ?, outcome_note = ?, completed_by = ?, completed_at = now()
                        where id = ? and admission_id = ? and status = 'OPEN'""")
                .params(o.status(), o.note(), a.userId(), id, admissionId).update() == 0) {
            throw ApiException.conflict("ALREADY_DONE", "That task is already closed.", "Refresh.");
        }
    }

    @PostMapping("/handovers")
    @ResponseStatus(HttpStatus.CREATED)
    void handover(@PathVariable UUID admissionId, @Valid @RequestBody Handover h) {
        Actor a = admitted(admissionId);
        nurseOnly(a);
        db.sql("""
                        insert into handover(id, admission_id, situation, background, assessment, recommendation, from_user)
                        values (?,?,?,?,?,?,?)""")
                .params(UUID.randomUUID(), admissionId, h.situation(), h.background(), h.assessment(), h.recommendation(), a.userId()).update();
    }

    @PostMapping("/handovers/{id}/acknowledge")
    void receive(@PathVariable UUID admissionId, @PathVariable UUID id) {
        Actor a = admitted(admissionId);
        nurseOnly(a);
        if (db.sql("""
                        update handover set acknowledged_by = ?, acknowledged_at = now()
                        where id = ? and admission_id = ? and from_user <> ? and acknowledged_at is null""")
                .params(a.userId(), id, admissionId, a.userId()).update() == 0) {
            throw ApiException.conflict("NOT_ALLOWED_NOW", "Another nurse must accept this handover, once.", "Refresh.");
        }
    }

    @PostMapping("/escalations")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void escalate(@PathVariable UUID admissionId, @Valid @RequestBody Text t) {
        Actor a = admitted(admissionId);
        nurseOnly(a);
        db.sql("insert into escalation(id, admission_id, reason, raised_by) values (?,?,?,?)")
                .params(UUID.randomUUID(), admissionId, t.text().trim(), a.userId()).update();
        tellDoctor(a.attendingId(), "URGENT: a nurse asks you to review an inpatient");
    }

    @PostMapping("/escalations/{id}/acknowledge")
    void respond(@PathVariable UUID admissionId, @PathVariable UUID id, @Valid @RequestBody Text t) {
        Actor a = admitted(admissionId);
        doctorOnly(a);
        if (db.sql("""
                        update escalation set acknowledged_by = ?, acknowledged_at = now(), response = ?
                        where id = ? and admission_id = ? and acknowledged_at is null""")
                .params(a.userId(), t.text().trim(), id, admissionId).update() == 0) {
            throw ApiException.conflict("ALREADY_DONE", "Already answered.", "Refresh.");
        }
    }

    @Scheduled(fixedDelay = 60_000)
    @Transactional
    public void remindEscalations() {
        db.sql("""
                        update escalation e set reminded_at = now() from admission x
                        where x.id = e.admission_id and x.status = 'ADMITTED' and e.acknowledged_at is null and e.reminded_at is null
                          and e.at < now() - make_interval(mins => ?) returning x.attending_id""")
                .param(ESCALATION_REMINDER_MINUTES).query(UUID.class).list()
                .forEach(p -> tellDoctor(p, "A nurse's urgent request is still unanswered"));
    }

    @PostMapping("/medicines")
    @ResponseStatus(HttpStatus.CREATED)
    void order(@PathVariable UUID admissionId, @Valid @RequestBody Order o) {
        Actor a = admitted(admissionId);
        doctorOnly(a);
        boolean asNeeded = Boolean.TRUE.equals(o.asNeeded());
        List<String> times = o.times() == null ? List.of() : o.times().stream().distinct().sorted().toList();
        if (asNeeded != times.isEmpty()) {
            throw ApiException.badRequest("TIMES", "Give the times of day, or mark it as needed, not both.");
        }
        db.sql("""
                        insert into med_order(id, admission_id, medicine, dose, route, times, as_needed, instructions, ordered_by)
                        values (?,?,?,?,?, string_to_array(?, ',')::time[], ?,?,?)""")
                .params(UUID.randomUUID(), admissionId, o.medicine().trim(), o.dose().trim(), o.route().trim(),
                        String.join(",", times), asNeeded, o.instructions(), a.userId()).update();
        audit.success(a.userId(), "INPATIENT_MEDICINE_ORDERED", "ADMISSION", admissionId, null, null);
    }

    @PostMapping("/medicines/{id}/stop")
    void stop(@PathVariable UUID admissionId, @PathVariable UUID id, @Valid @RequestBody Text reason) {
        Actor a = admitted(admissionId);
        doctorOnly(a);
        if (db.sql("""
                        update med_order set stopped_at = now(), stopped_by = ?, stop_reason = ?
                        where id = ? and admission_id = ? and stopped_at is null""")
                .params(a.userId(), reason.text().trim(), id, admissionId).update() == 0) {
            throw ApiException.conflict("ALREADY_DONE", "Already stopped.", "Refresh.");
        }
    }

    @PostMapping("/medicines/{id}/doses")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void dose(@PathVariable UUID admissionId, @PathVariable UUID id, @Valid @RequestBody Dose d) {
        Actor a = admitted(admissionId);
        nurseOnly(a);
        var o = db.sql("""
                        select as_needed, array_to_string(times, ',') "times", ordered_at "orderedAt", stopped_at "stoppedAt" from med_order
                        where id = ? and admission_id = ? for update""").params(id, admissionId).query().listOfRows().stream()
                .findFirst().orElseThrow(() -> ApiException.notFound("Medicine order"));
        if (o.get("stoppedAt") != null) {
            throw ApiException.conflict("STOPPED", "The doctor has stopped this medicine.", "Do not give it.");
        }
        boolean asNeeded = (boolean) o.get("as_needed");
        if ((asNeeded || !d.status().equals("GIVEN")) && (d.note() == null || d.note().isBlank())) {
            throw ApiException.badRequest("REASON_REQUIRED", "Give the reason.");
        }
        if (asNeeded ? d.dueAt() != null : dueToday(o, List.of()).stream().noneMatch(x -> x.get("dueAt").equals(d.dueAt()))) {
            throw ApiException.badRequest("NOT_DUE", "That is not one of today's doses on this order.");
        }
        if (db.sql("insert into med_administration(id, order_id, due_at, status, note, recorded_by) values (?,?,?,?,?,?) on conflict do nothing")
                .params(UUID.randomUUID(), id, d.dueAt() == null ? null : Timestamp.from(d.dueAt()), d.status(), d.note(), a.userId())
                .update() == 0) {
            throw ApiException.conflict("ALREADY_RECORDED", "This dose is already recorded. Do not give it again.", "Refresh.");
        }
    }

    // ---- theatre

    private Map<String, Object> procedure(UUID admissionId, UUID caseId, String status) {
        var c = db.sql("select * from procedure_case where id = ? and admission_id = ? for update").params(caseId, admissionId).query()
                .listOfRows().stream().findFirst().orElseThrow(() -> ApiException.notFound("Procedure"));
        if (!c.get("status").equals(status)) {
            throw ApiException.conflict("NOT_ALLOWED_NOW", "That step does not apply to this procedure now.", "Refresh.");
        }
        return c;
    }

    private static void inTheatreTeam(Actor a, Map<String, Object> c) {
        if (a.nurse() || !(c.get("surgeon_id").equals(a.practitionerId()) || Objects.equals(c.get("anaesthetist_id"), a.practitionerId()))) {
            throw ApiException.forbidden();
        }
    }

    @PostMapping("/procedures/{caseId}/consent")
    @Transactional
    void consent(@PathVariable UUID admissionId, @PathVariable UUID caseId, @Valid @RequestBody Consent body) {
        Actor a = actor(admissionId);
        inTheatreTeam(a, procedure(admissionId, caseId, "SCHEDULED"));
        db.sql("update procedure_case set consent_by = ?, consent_relation = ?, consent_recorded_by = ?, consent_at = now() where id = ?")
                .params(body.givenBy().trim(), body.relation().trim(), a.userId(), caseId).update();
        audit.success(a.userId(), "PROCEDURE_CONSENT_RECORDED", "PROCEDURE", caseId, null, null);
    }

    @PostMapping("/procedures/{caseId}/checklist")
    @Transactional
    void checklist(@PathVariable UUID admissionId, @PathVariable UUID caseId, @RequestBody Checklist body) {
        Actor a = admitted(admissionId);
        procedure(admissionId, caseId, "SCHEDULED");
        db.sql("""
                        update procedure_case set identity_checked = ?, site_checked = ?, fasting_checked = ?, allergies_checked = ?,
                          checklist_by = ? where id = ?""")
                .params(Boolean.TRUE.equals(body.identity()), Boolean.TRUE.equals(body.site()), Boolean.TRUE.equals(body.fasting()),
                        Boolean.TRUE.equals(body.allergies()), a.userId(), caseId).update();
    }

    /** Needs recorded consent and a full checklist, unless the team states why an emergency cannot wait. */
    @PostMapping("/procedures/{caseId}/start")
    @Transactional
    void start(@PathVariable UUID admissionId, @PathVariable UUID caseId, @Valid @RequestBody Start body) {
        Actor a = admitted(admissionId);
        var c = procedure(admissionId, caseId, "SCHEDULED");
        inTheatreTeam(a, c);
        boolean ready = c.get("consent_at") != null && (boolean) c.get("identity_checked") && (boolean) c.get("site_checked")
                && (boolean) c.get("fasting_checked") && (boolean) c.get("allergies_checked");
        String why = body.emergencyReason() == null || body.emergencyReason().isBlank() ? null : body.emergencyReason().trim();
        if (!ready && why == null) {
            throw ApiException.conflict("NOT_READY", "Consent or the safety checklist is incomplete.", "Complete them first.");
        }
        db.sql("update procedure_case set status = 'IN_PROGRESS', emergency_reason = ? where id = ?").params(ready ? null : why, caseId).update();
        audit.success(a.userId(), ready ? "PROCEDURE_STARTED" : "PROCEDURE_STARTED_EMERGENCY_OVERRIDE", "PROCEDURE", caseId, null, null);
    }

    @PostMapping("/procedures/{caseId}/complete")
    @Transactional
    void complete(@PathVariable UUID admissionId, @PathVariable UUID caseId) {
        Actor a = admitted(admissionId);
        inTheatreTeam(a, procedure(admissionId, caseId, "IN_PROGRESS"));
        if (db.sql("select count(*) from procedure_record where case_id = ? and kind = 'SURGICAL'").param(caseId)
                .query(Integer.class).single() == 0) {
            throw ApiException.conflict("NO_RECORD", "The surgical record is missing.", "The surgeon writes it first.");
        }
        db.sql("update procedure_case set status = 'COMPLETED' where id = ?").param(caseId).update();
    }

    /** Append-only: a correction is another entry. */
    @PostMapping("/procedures/{caseId}/records")
    @ResponseStatus(HttpStatus.CREATED)
    void record(@PathVariable UUID admissionId, @PathVariable UUID caseId, @Valid @RequestBody Record body) {
        Actor a = actor(admissionId);
        String column = body.kind().equals("SURGICAL") ? "surgeon_id" : "anaesthetist_id";
        if (a.nurse() || db.sql("select count(*) from procedure_case where id = ? and admission_id = ? and status <> 'CANCELLED' and "
                        + column + " = ?").params(caseId, admissionId, a.practitionerId()).query(Integer.class).single() == 0) {
            throw ApiException.forbidden();
        }
        db.sql("insert into procedure_record(id, case_id, kind, body, author_id) values (?,?,?,?,?)")
                .params(UUID.randomUUID(), caseId, body.kind(), body.body().trim(), a.userId()).update();
    }
}
