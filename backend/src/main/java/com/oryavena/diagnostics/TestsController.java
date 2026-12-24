package com.oryavena.diagnostics;

import com.oryavena.audit.AuditService;
import com.oryavena.clinical.Clinicians;
import com.oryavena.common.ApiException;
import com.oryavena.patient.PatientAccess;
import com.oryavena.patient.Scope;
import com.oryavena.security.Crypto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** Ordering and reading results, for patients and for the doctor who asked for the test. */
@RestController
@RequestMapping("/api/v1")
public class TestsController {
    record Find(@NotBlank @Size(min = 2, max = 100) String q) {
    }
    record Order(@NotNull UUID facilityId, @NotEmpty @Size(max = 20) List<UUID> testIds, UUID requestId, boolean homeCollection,
                 @Size(max = 500) String address, @NotBlank @Size(max = 60) String idempotencyKey) {
    }
    record Request(@NotBlank @Size(max = 1000) String tests, @Size(max = 1000) String notes) {
    }
    record Note(@NotBlank @Size(max = 300) String reason) {
    }

    private final JdbcClient db;
    private final PatientAccess access;
    private final Clinicians clinicians;
    private final Reports reports;
    private final Alerts alerts;
    private final Crypto crypto;
    private final AuditService audit;

    public TestsController(JdbcClient db, PatientAccess access, Clinicians clinicians, Reports reports, Alerts alerts,
                           Crypto crypto, AuditService audit) {
        this.db = db;
        this.access = access;
        this.clinicians = clinicians;
        this.reports = reports;
        this.alerts = alerts;
        this.crypto = crypto;
        this.audit = audit;
    }

    @PostMapping("/public/search/tests")
    List<Map<String, Object>> find(@Valid @RequestBody Find f) {
        return db.sql("""
                        select t.id "testId", t.name, t.kind, t.preparation, t.price_minor "priceMinor",
                               t.turnaround_hours "turnaroundHours", f.id "facilityId", f.name "facility", f.city, f.phone
                        from lab_test t join listed_facility f on f.id = t.facility_id
                        where f.type in ('LABORATORY','RADIOLOGY') and t.active and strpos(lower(t.name), lower(?)) > 0
                        order by f.city, f.name, t.name limit 100""").param(f.q().trim()).query().listOfRows();
    }

    @PostMapping("/clinician/encounters/{encounterId}/test-requests")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void request(@PathVariable UUID encounterId, @Valid @RequestBody Request body) {
        var c = clinicians.require();
        UUID patient = db.sql("""
                        insert into test_request(id, encounter_id, patient_id, practitioner_id, tests, notes)
                        select ?, id, patient_id, practitioner_id, ?, ? from encounter where id = ? and practitioner_id = ?
                        returning patient_id""")
                .params(UUID.randomUUID(), body.tests().trim(), body.notes(), encounterId, c.practitionerId())
                .query(UUID.class).optional().orElseThrow(ApiException::forbidden);
        alerts.tellPatient(patient, "Your doctor asked for tests");
        audit.success(c.userId(), "TESTS_REQUESTED", "ENCOUNTER", encounterId, clinicians.subject(patient), null);
    }

    @GetMapping("/patients/{patientId}/test-requests")
    List<Map<String, Object>> requests(@PathVariable UUID patientId) {
        var who = access.read(patientId, Scope.HEALTH);
        return db.sql("""
                        select q.id, q.tests, q.notes, q.created_at "createdAt", d.display_name "doctor",
                               exists (select 1 from lab_order o where o.request_id = q.id and o.status not in ('REJECTED','CANCELLED')) "booked"
                        from test_request q join practitioner d on d.id = q.practitioner_id join encounter e on e.id = q.encounter_id
                        where q.patient_id = ? and (? or not e.confidential) order by q.created_at desc limit 50""")
                .params(patientId, who.seesConfidential()).query().listOfRows();
    }

    @PostMapping("/patients/{patientId}/lab-orders")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, UUID> order(@PathVariable UUID patientId, @Valid @RequestBody Order body) {
        var who = access.write(patientId, Scope.HEALTH);
        var repeat = db.sql("select id from lab_order where created_by = ? and idempotency_key = ? and patient_id = ?")
                .params(who.userId(), body.idempotencyKey(), patientId).query(UUID.class).optional();
        if (repeat.isPresent()) {
            return Map.of("id", repeat.get());
        }
        if (body.requestId() != null && db.sql("""
                        select count(*) from test_request q join encounter e on e.id = q.encounter_id
                        where q.id = ? and q.patient_id = ? and (? or not e.confidential)""")
                .params(body.requestId(), patientId, who.seesConfidential()).query(Integer.class).single() == 0) {
            throw ApiException.notFound("Request");
        }
        if (body.homeCollection() && (body.address() == null || body.address().strip().length() < 8)) {
            throw ApiException.badRequest("ADDRESS", "Give the full address for sample collection.");
        }
        List<UUID> tests = body.testIds().stream().distinct().toList();
        UUID id = UUID.randomUUID();
        if (db.sql("""
                        insert into lab_order(id, facility_id, patient_id, request_id, home_collection, address, total_minor,
                          created_by, idempotency_key)
                        select ?, f.id, ?, ?, ?, ?, 0, ?, ? from listed_facility f
                        where f.id = ? and f.type in ('LABORATORY','RADIOLOGY')""")
                .params(id, patientId, body.requestId(), body.homeCollection(),
                        body.homeCollection() ? crypto.encrypt(body.address().strip().getBytes(StandardCharsets.UTF_8)) : null,
                        who.userId(), body.idempotencyKey(), body.facilityId()).update() == 0) {
            throw ApiException.notFound("Centre");
        }
        for (UUID test : tests) {
            if (db.sql("""
                            insert into lab_order_item(id, order_id, test_id, price_minor)
                            select ?, ?, id, price_minor from lab_test where id = ? and facility_id = ? and active""")
                    .params(UUID.randomUUID(), id, test, body.facilityId()).update() == 0) {
                throw ApiException.badRequest("TEST", "A chosen test is not offered by this centre.");
            }
        }
        db.sql("update lab_order set total_minor = (select sum(price_minor) from lab_order_item where order_id = ?) where id = ?")
                .params(id, id).update();
        db.sql("insert into lab_event(order_id, actor_id, event) values (?,?,'REQUESTED')").params(id, who.userId()).update();
        alerts.tellStaff(body.facilityId(), "LAB_TECHNICIAN", "A new test booking is waiting");
        audit.success(who.userId(), "TEST_ORDERED", "LAB_ORDER", id, who.subjectUserId(), null);
        return Map.of("id", id);
    }

    private static final String VISIBLE = " " + """
             from lab_order o join facility f on f.id = o.facility_id left join test_request q on q.id = o.request_id
             left join encounter e on e.id = q.encounter_id
             where o.patient_id = ? and (? or e.confidential is not true)""";

    @GetMapping("/patients/{patientId}/lab-orders")
    List<Map<String, Object>> orders(@PathVariable UUID patientId) {
        var who = access.read(patientId, Scope.HEALTH);
        var list = db.sql("""
                        select o.id, o.status, o.status_reason "reason", o.accession_no "accessionNo", o.scheduled_for "scheduledFor",
                               o.total_minor "totalMinor", o.created_at "createdAt", f.name "facility", f.phone"""
                        + VISIBLE + " order by o.created_at desc limit 50")
                .params(patientId, who.seesConfidential()).query().listOfRows();
        list.forEach(o -> o.put("items", reports.items((UUID) o.get("id"), false)));
        return list;
    }

    /** One measured value over time, from released reports only. Units are shown because laboratories differ. */
    @GetMapping("/patients/{patientId}/result-trend")
    List<Map<String, Object>> trend(@PathVariable UUID patientId, @RequestParam @Size(max = 120) String name) {
        var who = access.read(patientId, Scope.HEALTH);
        return db.sql("""
                        select v.value, v.unit, v.ref_low "refLow", v.ref_high "refHigh", v.flag, r.created_at "at", f.name "facility"
                        from lab_order o join facility f on f.id = o.facility_id left join test_request q on q.id = o.request_id
                        left join encounter e on e.id = q.encounter_id
                        join lab_order_item i on i.order_id = o.id
                        join lab_report r on r.item_id = i.id and r.version = (select max(version) from lab_report x
                             where x.item_id = i.id and x.status = 'RELEASED')
                        join lab_value v on v.item_id = r.item_id and v.version = r.version
                        where o.patient_id = ? and (? or e.confidential is not true) and lower(v.name) = lower(?)
                        order by r.created_at limit 200""")
                .params(patientId, who.seesConfidential(), name).query().listOfRows();
    }

    private void requireVisible(UUID patientId, UUID orderId, boolean seesConfidential) {
        if (db.sql("select count(*)" + VISIBLE + " and o.id = ?").params(patientId, seesConfidential, orderId)
                .query(Integer.class).single() == 0) {
            throw ApiException.notFound("Order");
        }
    }

    @PostMapping("/patients/{patientId}/lab-orders/{id}/cancel")
    @Transactional
    void cancel(@PathVariable UUID patientId, @PathVariable UUID id) {
        var who = access.write(patientId, Scope.HEALTH);
        requireVisible(patientId, id, who.seesConfidential());
        if (db.sql("update lab_order set status = 'CANCELLED' where id = ? and status in ('REQUESTED','ACCEPTED')").param(id).update() == 0) {
            throw ApiException.conflict("NOT_CANCELLABLE", "The sample has already been taken.", "Call the centre.");
        }
        db.sql("insert into lab_event(order_id, actor_id, event) values (?,?,'CANCELLED')").params(id, who.userId()).update();
    }

    @GetMapping("/patients/{patientId}/lab-orders/{id}/files/{attachmentId}")
    ResponseEntity<byte[]> file(@PathVariable UUID patientId, @PathVariable UUID id, @PathVariable UUID attachmentId) {
        var who = access.read(patientId, Scope.HEALTH);
        requireVisible(patientId, id, who.seesConfidential());
        // Files appear only once their report is released.
        if (db.sql("""
                        select count(*) from lab_attachment a join lab_report r on r.item_id = a.item_id and r.status = 'RELEASED'
                        where a.id = ?""").param(attachmentId).query(Integer.class).single() == 0) {
            throw ApiException.notFound("File");
        }
        audit.success(who.userId(), "REPORT_FILE_VIEWED", "LAB_ORDER", id, who.subjectUserId(), null);
        return reports.attachment(id, attachmentId);
    }

    /** Released reports for tests this doctor asked for, with critical ones awaiting them first. */
    @GetMapping("/clinician/results")
    List<Map<String, Object>> results() {
        var c = clinicians.require();
        var list = db.sql("""
                        select * from (select o.id, o.patient_id "patientId", p.full_name "patient", f.name "facility", o.created_at "createdAt",
                               (select a.id from critical_alert a join lab_order_item i on i.id = a.item_id
                                  where i.order_id = o.id and a.acknowledged_at is null limit 1) "alertId"
                        from lab_order o join test_request q on q.id = o.request_id join patient p on p.id = o.patient_id
                        join facility f on f.id = o.facility_id
                        where q.practitioner_id = ? and exists (select 1 from lab_order_item i join lab_report r on r.item_id = i.id
                              where i.order_id = o.id and r.status = 'RELEASED')
                        ) t order by "alertId" is null, "createdAt" desc limit 100""").param(c.practitionerId()).query().listOfRows();
        list.forEach(o -> {
            o.put("items", reports.items((UUID) o.get("id"), false));
            audit.success(c.userId(), "RESULTS_VIEWED", "LAB_ORDER", o.get("id"), clinicians.subject((UUID) o.get("patientId")), null);
        });
        return list;
    }

    @PostMapping("/clinician/alerts/{id}/acknowledge")
    @Transactional
    void acknowledge(@PathVariable UUID id, @Valid @RequestBody Note body) {
        var c = clinicians.require();
        if (db.sql("""
                        select count(*) from critical_alert a join lab_order_item i on i.id = a.item_id
                        join lab_order o on o.id = i.order_id join test_request q on q.id = o.request_id
                        where a.id = ? and q.practitioner_id = ?""").params(id, c.practitionerId()).query(Integer.class).single() == 0) {
            throw ApiException.forbidden();
        }
        alerts.acknowledge(id, c.userId(), body.reason());
        audit.success(c.userId(), "CRITICAL_ACKNOWLEDGED", "ALERT", id, null, null);
    }
}
