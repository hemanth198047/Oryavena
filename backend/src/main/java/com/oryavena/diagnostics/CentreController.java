package com.oryavena.diagnostics;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.common.DocumentStorage;
import com.oryavena.security.Crypto;
import com.oryavena.security.CurrentUser;
import com.oryavena.tenancy.AccessPolicy;
import com.oryavena.tenancy.Permission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;

import static com.oryavena.tenancy.Permission.*;

/** The laboratory or imaging centre. A result is entered by one person and released by a different signatory. */
@RestController
@RequestMapping("/api/v1/diagnostics")
public class CentreController {
    record Parameter(@NotBlank @Size(max = 120) String name, @Size(max = 30) String unit, BigDecimal refLow, BigDecimal refHigh,
                     BigDecimal criticalLow, BigDecimal criticalHigh) {
    }
    record Test(@NotBlank @Size(max = 160) String name, @NotNull @Pattern(regexp = "LAB|IMAGING") String kind,
                @Size(max = 100) String specimen, @Size(max = 500) String preparation, @Min(0) @Max(100_000_000) long price,
                @Min(1) @Max(2000) int turnaroundHours, @Size(max = 60) List<@Valid Parameter> parameters) {
    }
    record Change(@Min(0) @Max(100_000_000) long price, boolean active) {
    }
    record Accept(Instant scheduledFor) {
    }
    record Reason(@NotBlank @Size(max = 300) String reason) {
    }
    record Value(@Min(0) int position, @NotBlank @Size(max = 100) String value) {
    }
    record Result(@Size(max = 60) List<@Valid Value> values, @Size(max = 8000) String narrative,
                  @Size(max = 2000) String conclusion, @Size(max = 500) String changeReason) {
    }
    record Release(@Min(1) int version) {
    }

    private final JdbcClient db;
    private final AccessPolicy policy;
    private final Reports reports;
    private final Alerts alerts;
    private final AuditService audit;
    private final Crypto crypto;
    private final DocumentStorage storage;

    public CentreController(JdbcClient db, AccessPolicy policy, Reports reports, Alerts alerts, AuditService audit,
                            Crypto crypto, DocumentStorage storage) {
        this.db = db;
        this.policy = policy;
        this.reports = reports;
        this.alerts = alerts;
        this.audit = audit;
        this.crypto = crypto;
        this.storage = storage;
    }

    private UUID require(UUID facilityId, Permission permission) {
        var f = db.sql("select org_id, branch_id from listed_facility where id = ? and type in ('LABORATORY','RADIOLOGY')")
                .param(facilityId).query().listOfRows().stream().findFirst().orElseThrow(ApiException::forbidden);
        var grants = policy.require((UUID) f.get("org_id"), permission);
        if (grants.stream().noneMatch(g -> g.branchId() == null || g.branchId().equals(f.get("branch_id")))) {
            throw ApiException.forbidden();
        }
        return CurrentUser.get().userId();
    }

    @GetMapping("/centres")
    List<Map<String, Object>> centres() {
        return db.sql("""
                        select f.id, f.name, f.city, bool_or(m.role = 'DIAGNOSTIC_SIGNATORY') "canSign" from listed_facility f
                        join membership m on m.org_id = f.org_id and (m.branch_id is null or m.branch_id = f.branch_id)
                        where f.type in ('LABORATORY','RADIOLOGY') and m.user_id = ? and m.status = 'ACTIVE'
                          and m.role in ('ORG_ADMIN','BRANCH_ADMIN','LAB_TECHNICIAN','DIAGNOSTIC_SIGNATORY')
                        group by f.id, f.name, f.city order by f.name""")
                .param(CurrentUser.get().userId()).query().listOfRows();
    }

    @GetMapping("/{fid}/tests")
    List<Map<String, Object>> tests(@PathVariable UUID fid) {
        require(fid, LAB_CATALOGUE);
        var tests = db.sql("""
                        select id, name, kind, specimen, preparation, price_minor "priceMinor", turnaround_hours "turnaroundHours", active
                        from lab_test where facility_id = ? order by name""").param(fid).query().listOfRows();
        tests.forEach(t -> t.put("parameters", parameters((UUID) t.get("id"))));
        return tests;
    }

    private List<Map<String, Object>> parameters(UUID testId) {
        return db.sql("""
                        select position, name, unit, ref_low "refLow", ref_high "refHigh", critical_low "criticalLow",
                               critical_high "criticalHigh" from lab_parameter where test_id = ? order by position""")
                .param(testId).query().listOfRows();
    }

    @PostMapping("/{fid}/tests")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, UUID> addTest(@PathVariable UUID fid, @Valid @RequestBody Test t) {
        UUID me = require(fid, LAB_CATALOGUE);
        UUID id = UUID.randomUUID();
        if (db.sql("""
                        insert into lab_test(id, facility_id, name, kind, specimen, preparation, price_minor, turnaround_hours)
                        values (?,?,?,?,?,?,?,?) on conflict do nothing""")
                .params(id, fid, t.name().trim(), t.kind(), t.specimen(), t.preparation(), t.price(), t.turnaroundHours())
                .update() == 0) {
            throw ApiException.conflict("DUPLICATE", "This test is already in your list.", "Edit the existing one.");
        }
        int position = 0;
        for (Parameter p : t.parameters() == null ? List.<Parameter>of() : t.parameters()) {
            db.sql("""
                            insert into lab_parameter(test_id, position, name, unit, ref_low, ref_high, critical_low, critical_high)
                            values (?,?,?,?,?,?,?,?)""")
                    .params(id, position++, p.name().trim(), p.unit(), p.refLow(), p.refHigh(), p.criticalLow(), p.criticalHigh())
                    .update();
        }
        audit.success(me, "LAB_TEST_ADDED", "LAB_TEST", id, null, null);
        return Map.of("id", id);
    }

    @PutMapping("/{fid}/tests/{id}")
    void changeTest(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Change c) {
        UUID me = require(fid, LAB_CATALOGUE);
        if (db.sql("update lab_test set price_minor = ?, active = ? where id = ? and facility_id = ?")
                .params(c.price(), c.active(), id, fid).update() == 1) {
            audit.success(me, "LAB_TEST_CHANGED", "LAB_TEST", id, null, null);
        }
    }

    @GetMapping("/{fid}/orders")
    List<Map<String, Object>> orderList(@PathVariable UUID fid) {
        UUID me = require(fid, LAB_WORK);
        var list = db.sql("""
                        select o.id, o.status, o.status_reason "reason", o.accession_no "accessionNo", o.home_collection "homeCollection",
                               o.address, o.scheduled_for "scheduledFor", o.created_at "createdAt", p.full_name "patient",
                               p.date_of_birth "dateOfBirth", p.sex, d.display_name "doctor", q.notes "doctorNotes"
                        from lab_order o join patient p on p.id = o.patient_id
                        left join test_request q on q.id = o.request_id left join practitioner d on d.id = q.practitioner_id
                        where o.facility_id = ? order by (o.status in ('COMPLETED','REJECTED','CANCELLED')), o.created_at desc
                        limit 100""").param(fid).query().listOfRows();
        list.forEach(o -> {
            if (o.get("address") != null) {
                o.put("address", new String(crypto.decrypt((byte[]) o.get("address")), StandardCharsets.UTF_8));
            }
            var items = reports.items((UUID) o.get("id"), true);
            items.forEach(i -> i.put("parameters", parameters((UUID) i.get("testId"))));
            o.put("items", items);
        });
        audit.success(me, "LAB_ORDERS_VIEWED", "FACILITY", fid, null, null);
        return list;
    }

    private Map<String, Object> order(UUID fid, UUID id, String... from) {
        var o = db.sql("select * from lab_order where id = ? and facility_id = ? for update").params(id, fid)
                .query().listOfRows().stream().findFirst().orElseThrow(() -> ApiException.notFound("Order"));
        if (!Arrays.asList(from).contains((String) o.get("status"))) {
            throw ApiException.conflict("NOT_ALLOWED_NOW", "That step does not apply to this order now.", "Refresh the list.");
        }
        return o;
    }

    private void event(UUID orderId, UUID actor, String event, String note) {
        db.sql("insert into lab_event(order_id, actor_id, event, note) values (?,?,?,?)")
                .params(orderId, actor, event, note).update();
    }

    @PostMapping("/{fid}/orders/{id}/accept")
    @Transactional
    void accept(@PathVariable UUID fid, @PathVariable UUID id, @RequestBody Accept body) {
        UUID me = require(fid, LAB_WORK);
        var o = order(fid, id, "REQUESTED");
        db.sql("update lab_order set status = 'ACCEPTED', scheduled_for = ? where id = ?")
                .params(body.scheduledFor() == null ? null : Timestamp.from(body.scheduledFor()), id).update();
        event(id, me, "ACCEPTED", null);
        alerts.tellPatient((UUID) o.get("patient_id"), "Your test booking was accepted. Check the preparation instructions");
    }

    @PostMapping("/{fid}/orders/{id}/reject")
    @Transactional
    void reject(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Reason r) {
        UUID me = require(fid, LAB_WORK);
        var o = order(fid, id, "REQUESTED", "ACCEPTED");
        db.sql("update lab_order set status = 'REJECTED', status_reason = ? where id = ?").params(r.reason(), id).update();
        event(id, me, "REJECTED", r.reason());
        alerts.tellPatient((UUID) o.get("patient_id"), "A test booking could not be accepted");
    }

    /** Labels the sample (or marks the scan as done). */
    @PostMapping("/{fid}/orders/{id}/collect")
    @Transactional
    Map<String, Object> collect(@PathVariable UUID fid, @PathVariable UUID id) {
        UUID me = require(fid, LAB_WORK);
        order(fid, id, "ACCEPTED");
        String accession = db.sql("""
                        update lab_order set status = 'SAMPLE_COLLECTED', status_reason = null,
                          accession_no = 'ORY-' || lpad(nextval('lab_accession')::text, 7, '0')
                        where id = ? returning accession_no""").param(id).query(String.class).single();
        event(id, me, "COLLECTED", accession);
        return Map.of("accessionNo", accession);
    }

    /** Spoiled or wrong sample: back to collection, with the reason kept. Not after a report is released. */
    @PostMapping("/{fid}/orders/{id}/reject-sample")
    @Transactional
    void rejectSample(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Reason r) {
        UUID me = require(fid, LAB_WORK);
        var o = order(fid, id, "SAMPLE_COLLECTED");
        if (db.sql("select count(*) from lab_report r join lab_order_item i on i.id = r.item_id where i.order_id = ?")
                .param(id).query(Integer.class).single() > 0) {
            throw ApiException.conflict("RESULTS_EXIST", "Results were already entered for this sample.", "Amend them instead.");
        }
        db.sql("update lab_order set status = 'ACCEPTED', status_reason = ? where id = ?")
                .params("Sample rejected: " + r.reason(), id).update();
        event(id, me, "SAMPLE_REJECTED", r.reason());
        alerts.tellPatient((UUID) o.get("patient_id"), "A new sample is needed for your test");
    }

    private record Item(UUID id, UUID orderId, UUID testId, int version, boolean released) {
    }

    private Item item(UUID fid, UUID itemId) {
        UUID orderId = db.sql("select order_id from lab_order_item where id = ?").param(itemId).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.notFound("Test"));
        order(fid, orderId, "SAMPLE_COLLECTED", "COMPLETED");
        return db.sql("""
                        select i.id, i.order_id, i.test_id,
                          coalesce((select max(version) from lab_report r where r.item_id = i.id), 0),
                          exists (select 1 from lab_report r where r.item_id = i.id and r.status = 'RELEASED')
                        from lab_order_item i where i.id = ?""").param(itemId)
                .query((rs, n) -> new Item(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class),
                        rs.getInt(4), rs.getBoolean(5))).single();
    }

    @PostMapping("/{fid}/items/{itemId}/result")
    @Transactional
    void enter(@PathVariable UUID fid, @PathVariable UUID itemId, @Valid @RequestBody Result r) {
        UUID me = require(fid, LAB_WORK);
        Item item = item(fid, itemId);
        if (item.released() && (r.changeReason() == null || r.changeReason().isBlank())) {
            throw ApiException.badRequest("REASON_REQUIRED", "Say why a released report is being amended.");
        }
        var parameters = parameters(item.testId());
        List<Value> values = r.values() == null ? List.of() : r.values();
        boolean narrative = r.narrative() != null && !r.narrative().isBlank();
        // Every listed parameter needs exactly one value, so nothing is silently left out.
        if (values.stream().map(Value::position).distinct().count() != parameters.size() || values.size() != parameters.size()
                || values.stream().anyMatch(v -> v.position() >= parameters.size()) || (parameters.isEmpty() && !narrative)) {
            throw ApiException.badRequest("INCOMPLETE", "Fill in every value, or write the report.");
        }
        int version = item.version() + 1;
        db.sql("insert into lab_report(item_id, version, status, narrative, conclusion, entered_by, change_reason) values (?,?,'ENTERED',?,?,?,?)")
                .params(itemId, version, r.narrative(), r.conclusion(), me, item.released() ? r.changeReason() : null).update();
        for (Value v : values) {
            var p = parameters.get(v.position());
            BigDecimal number = number(v.value());
            if (number == null && (p.get("refLow") != null || p.get("refHigh") != null || p.get("criticalLow") != null
                    || p.get("criticalHigh") != null)) {
                throw ApiException.badRequest("NOT_A_NUMBER", p.get("name") + " must be a number.");
            }
            db.sql("""
                            insert into lab_value(item_id, version, position, name, unit, value, value_num, ref_low, ref_high, flag)
                            values (?,?,?,?,?,?,?,?,?,?)""")
                    .params(itemId, version, v.position(), p.get("name"), p.get("unit"), v.value().trim(), number, p.get("refLow"),
                            p.get("refHigh"), flag(number, p)).update();
        }
        event(item.orderId(), me, "RESULT_ENTERED", null);
    }

    private static BigDecimal number(String s) {
        try {
            return new BigDecimal(s.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String flag(BigDecimal n, Map<String, Object> p) {
        if (n == null) {
            return null;
        }
        BigDecimal cl = (BigDecimal) p.get("criticalLow"), ch = (BigDecimal) p.get("criticalHigh"),
                lo = (BigDecimal) p.get("refLow"), hi = (BigDecimal) p.get("refHigh");
        if (cl != null && n.compareTo(cl) <= 0) return "CRITICAL_LOW";
        if (ch != null && n.compareTo(ch) >= 0) return "CRITICAL_HIGH";
        if (lo != null && n.compareTo(lo) < 0) return "LOW";
        if (hi != null && n.compareTo(hi) > 0) return "HIGH";
        return null;
    }

    /** Signatory only, never the person who entered it. Releasing makes it visible to patient and doctor. */
    @PostMapping("/{fid}/items/{itemId}/release")
    @Transactional
    void release(@PathVariable UUID fid, @PathVariable UUID itemId, @Valid @RequestBody Release body) {
        UUID me = require(fid, LAB_VERIFY);
        Item item = item(fid, itemId);
        if (item.version() != body.version()) {
            throw ApiException.conflict("STALE", "The result changed since you read it.", "Read it again.");
        }
        int next = item.version() + 1;
        if (db.sql("""
                        insert into lab_report(item_id, version, status, narrative, conclusion, entered_by, released_by, change_reason)
                        select item_id, ?, 'RELEASED', narrative, conclusion, entered_by, ?, change_reason from lab_report
                        where item_id = ? and version = ? and status = 'ENTERED' and entered_by <> ?""")
                .params(next, me, itemId, item.version(), me).update() == 0) {
            throw ApiException.conflict("SECOND_PERSON", "Nothing to release, or you entered this result yourself.",
                    "A different signatory must release it.");
        }
        db.sql("""
                        insert into lab_value(item_id, version, position, name, unit, value, value_num, ref_low, ref_high, flag)
                        select item_id, ?, position, name, unit, value, value_num, ref_low, ref_high, flag from lab_value
                        where item_id = ? and version = ?""").params(next, itemId, item.version()).update();
        boolean critical = db.sql("select count(*) from lab_value where item_id = ? and version = ? and flag like 'CRITICAL%'")
                .params(itemId, next).query(Integer.class).single() > 0;
        db.sql("""
                        update lab_order o set status = 'COMPLETED' where o.id = ? and not exists (
                          select 1 from lab_order_item i where i.order_id = o.id and not exists (
                            select 1 from lab_report r where r.item_id = i.id and r.status = 'RELEASED'))""")
                .param(item.orderId()).update();
        UUID patient = db.sql("select patient_id from lab_order where id = ?").param(item.orderId()).query(UUID.class).single();
        alerts.tellPatient(patient, critical ? "A test report needs prompt medical attention. Contact your doctor now; in an emergency call 112"
                : item.released() ? "A test report was corrected" : "A test report is ready");
        if (critical) {
            alerts.raise(itemId, fid);
        }
        event(item.orderId(), me, "RELEASED", null);
        audit.success(me, "REPORT_RELEASED", "LAB_ITEM", itemId, null, null);
    }

    @PostMapping(value = "/{fid}/items/{itemId}/attachment", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void attach(@PathVariable UUID fid, @PathVariable UUID itemId, @RequestParam MultipartFile file) throws IOException {
        UUID me = require(fid, LAB_WORK);
        Item item = item(fid, itemId);
        // A released report is not quietly changed; files are added before release.
        if (item.released()) {
            throw ApiException.conflict("RELEASED", "Files cannot be added to a released report.", "Amend the report text instead.");
        }
        byte[] data = file.getBytes();
        String mime = DocumentStorage.sniff(data);
        UUID key = UUID.randomUUID();
        storage.put(key, data);
        db.sql("insert into lab_attachment(id, item_id, mime, storage_key, uploaded_by) values (?,?,?,?,?)")
                .params(UUID.randomUUID(), itemId, mime, key, me).update();
        event(item.orderId(), me, "FILE_ATTACHED", null);
    }

    @GetMapping("/{fid}/orders/{id}/files/{attachmentId}")
    ResponseEntity<byte[]> file(@PathVariable UUID fid, @PathVariable UUID id, @PathVariable UUID attachmentId) {
        UUID me = require(fid, LAB_WORK);
        order(fid, id, "SAMPLE_COLLECTED", "COMPLETED");
        audit.success(me, "REPORT_FILE_VIEWED", "LAB_ORDER", id, null, null);
        return reports.attachment(id, attachmentId);
    }

    @GetMapping("/{fid}/alerts")
    List<Map<String, Object>> openAlerts(@PathVariable UUID fid) {
        require(fid, LAB_VERIFY);
        return db.sql("""
                        select a.id, a.created_at "createdAt", a.escalated_at is not null "escalated", t.name "test",
                               p.full_name "patient", o.accession_no "accessionNo"
                        from critical_alert a join lab_order_item i on i.id = a.item_id join lab_order o on o.id = i.order_id
                        join lab_test t on t.id = i.test_id join patient p on p.id = o.patient_id
                        where o.facility_id = ? and a.acknowledged_at is null order by a.created_at""").param(fid).query().listOfRows();
    }

    @PostMapping("/{fid}/alerts/{alertId}/acknowledge")
    @Transactional
    void acknowledge(@PathVariable UUID fid, @PathVariable UUID alertId, @Valid @RequestBody Reason r) {
        UUID me = require(fid, LAB_VERIFY);
        if (db.sql("""
                        select count(*) from critical_alert a join lab_order_item i on i.id = a.item_id
                        join lab_order o on o.id = i.order_id where a.id = ? and o.facility_id = ?""")
                .params(alertId, fid).query(Integer.class).single() == 0) {
            throw ApiException.notFound("Alert");
        }
        alerts.acknowledge(alertId, me, r.reason());
        audit.success(me, "CRITICAL_ACKNOWLEDGED", "ALERT", alertId, null, null);
    }
}
