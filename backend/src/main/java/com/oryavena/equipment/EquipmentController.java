package com.oryavena.equipment;

import com.oryavena.audit.AuditService;
import com.oryavena.care.CareAccess;
import com.oryavena.clinical.Clinicians;
import com.oryavena.common.ApiException;
import com.oryavena.security.CurrentUser;
import com.oryavena.security.Crypto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static com.oryavena.tenancy.Permission.*;

/** Suppliers: catalogue, serial units, delivery, return inspection and deposit refunds. */
@RestController
@RequestMapping("/api/v1")
public class EquipmentController {
    record Model(@NotNull UUID branchId, @NotBlank @Size(max = 120) String name,
                 @NotNull @Pattern(regexp = "WHEELCHAIR|HOSPITAL_BED|WALKING_AID|BP_MONITOR|GLUCOSE_MONITOR|REHABILITATION|OTHER") String category,
                 @Size(max = 1000) String description, @Min(1) @Max(10_000_000) Long dailyRent, @Min(1) @Max(1_000_000_000) Long salePrice,
                 @Min(0) @Max(100_000_000) long deposit, @Min(0) @Max(10_000_000) long deliveryFee, @NotNull Boolean regulated) {
    }
    record Unit(@NotBlank @Size(max = 60) String serial) {
    }
    record Condition(@NotNull @Pattern(regexp = "AVAILABLE|CLEANING|MAINTENANCE|RETIRED") String condition, @NotBlank @Size(max = 300) String note) {
    }
    record Confirm(@NotNull UUID unitId, @Size(max = 300) String checkNote) {
    }
    record Payment(@NotNull @Pattern(regexp = "CASH|UPI|CARD|BANK") String method, @Size(max = 80) String reference) {
    }
    record Inspection(@Min(0) @Max(100_000_000) long damage, @NotBlank @Size(max = 500) String note) {
    }
    record Refund(@NotBlank @Size(max = 80) String reference) {
    }
    record Reason(@NotBlank @Size(max = 300) String text) {
    }

    private final JdbcClient db;
    private final CareAccess access;
    private final AuditService audit;
    private final Clinicians clinicians;
    private final Crypto crypto;

    public EquipmentController(JdbcClient db, CareAccess access, AuditService audit, Clinicians clinicians, Crypto crypto) {
        this.db = db;
        this.access = access;
        this.audit = audit;
        this.clinicians = clinicians;
        this.crypto = crypto;
    }

    @PostMapping("/equipment/{org}/models")
    @ResponseStatus(HttpStatus.CREATED)
    void addModel(@PathVariable UUID org, @Valid @RequestBody Model m) {
        access.require(org, m.branchId(), CARE_MANAGE);
        access.branchExists(org, m.branchId());
        if (m.dailyRent() == null && m.salePrice() == null) {
            throw ApiException.badRequest("PRICE_NEEDED", "Give a daily rent, a sale price, or both.");
        }
        db.sql("""
                        insert into equipment_model(id, org_id, branch_id, name, category, description, daily_rent_minor, sale_price_minor,
                          deposit_minor, delivery_fee_minor, regulated) values (?,?,?,?,?,?,?,?,?,?,?)""")
                .params(UUID.randomUUID(), org, m.branchId(), m.name().trim(), m.category(), m.description(), m.dailyRent(), m.salePrice(),
                        m.deposit(), m.deliveryFee(), m.regulated()).update();
    }

    @GetMapping("/equipment/{org}/models")
    List<Map<String, Object>> models(@PathVariable UUID org) {
        var branches = access.branches(org, CARE_DESK);
        var list = db.sql("""
                        select id, name, category, daily_rent_minor "dailyRentMinor", sale_price_minor "salePriceMinor",
                               deposit_minor "depositMinor", regulated, active from equipment_model
                        where org_id = :org and branch_id in (:branches) order by name""")
                .param("org", org).param("branches", branches).query().listOfRows();
        list.forEach(m -> m.put("units", db.sql("""
                        select u.id, u.serial, u.condition,
                               exists (select 1 from equipment_order o where o.unit_id = u.id and o.status = 'DELIVERED' and o.kind = 'RENTAL') "out"
                        from equipment_unit u where u.model_id = ? order by u.serial""").param(m.get("id")).query().listOfRows()));
        return list;
    }

    private Map<String, Object> model(UUID id) {
        return db.sql("select * from equipment_model where id = ?").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(ApiException::forbidden);
    }

    @PostMapping("/equipment-models/{modelId}/units")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void addUnit(@PathVariable UUID modelId, @Valid @RequestBody Unit u) {
        var m = model(modelId);
        UUID me = access.require((UUID) m.get("org_id"), (UUID) m.get("branch_id"), CARE_MANAGE);
        UUID id = UUID.randomUUID();
        if (db.sql("insert into equipment_unit(id, model_id, org_id, serial) values (?,?,?,?) on conflict do nothing")
                .params(id, modelId, m.get("org_id"), u.serial().trim()).update() == 0) {
            throw ApiException.conflict("DUPLICATE", "That serial number is already registered.", "Check the serial.");
        }
        log(id, "REGISTERED", null, me);
    }

    private void log(UUID unitId, String action, String note, UUID actor) {
        db.sql("insert into unit_log(unit_id, action, note, actor_id) values (?,?,?,?)").params(unitId, action, note, actor).update();
    }

    private Map<String, Object> unit(UUID id) {
        return db.sql("""
                        select u.*, m.branch_id from equipment_unit u join equipment_model m on m.id = u.model_id
                        where u.id = ? for update of u""").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(ApiException::forbidden);
    }

    /** Cleaning and maintenance are recorded; a unit is offered again only after someone marks it available. */
    @PostMapping("/equipment-units/{unitId}/condition")
    @Transactional
    void condition(@PathVariable UUID unitId, @Valid @RequestBody Condition c) {
        var u = unit(unitId);
        UUID me = access.require((UUID) u.get("org_id"), (UUID) u.get("branch_id"), CARE_DESK);
        if (u.get("condition").equals("SOLD") || db.sql("select count(*) from equipment_order where unit_id = ? and status = 'DELIVERED' and kind = 'RENTAL'")
                .param(unitId).query(Integer.class).single() > 0) {
            throw ApiException.conflict("UNIT_OUT", "That unit is sold or with a patient.", "Record the return first.");
        }
        db.sql("update equipment_unit set condition = ? where id = ?").params(c.condition(), unitId).update();
        log(unitId, c.condition(), c.note().trim(), me);
    }

    @GetMapping("/equipment-units/{unitId}/log")
    List<Map<String, Object>> history(@PathVariable UUID unitId) {
        var u = unit(unitId);
        access.require((UUID) u.get("org_id"), (UUID) u.get("branch_id"), CARE_DESK);
        return db.sql("select action, note, at from unit_log where unit_id = ? order by id").param(unitId).query().listOfRows();
    }

    @GetMapping("/equipment/{org}/orders")
    List<Map<String, Object>> orders(@PathVariable UUID org) {
        var branches = access.branches(org, CARE_DESK);
        var list = db.sql("""
                        select o.id, o.model_id "modelId", m.name "item", m.regulated, p.full_name "patient", o.kind, o.from_date::text "fromDate",
                               o.to_date::text "toDate", o.status, o.charge_minor "chargeMinor", o.deposit_minor "depositMinor",
                               o.delivery_minor "deliveryMinor", o.paid_at "paidAt", o.damage_minor "damageMinor",
                               o.refund_minor "refundMinor", o.refunded_at "refundedAt", u.serial, o.address,
                               (o.status = 'DELIVERED' and o.kind = 'RENTAL' and o.to_date < (now() at time zone 'Asia/Kolkata')::date) "overdue"
                        from equipment_order o join equipment_model m on m.id = o.model_id join patient p on p.id = o.patient_id
                        left join equipment_unit u on u.id = o.unit_id
                        where o.org_id = :org and o.branch_id in (:branches) order by o.created_at desc limit 100""")
                .param("org", org).param("branches", branches).query().listOfRows();
        list.forEach(o -> {
            boolean open = List.of("REQUESTED", "CONFIRMED", "DELIVERED").contains(o.get("status"));
            byte[] address = (byte[]) o.remove("address");
            if (open) {
                o.put("address", new String(crypto.decrypt(address), StandardCharsets.UTF_8));
            }
        });
        return list;
    }

    private Map<String, Object> order(UUID id) {
        return db.sql("select * from equipment_order where id = ? for update").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(ApiException::forbidden);
    }

    private Map<String, Object> desk(UUID id) {
        var o = order(id);
        access.require((UUID) o.get("org_id"), (UUID) o.get("branch_id"), CARE_DESK);
        return o;
    }

    private static ApiException moved() {
        return ApiException.conflict("WRONG_STATE", "The order has moved on.", "Refresh the list.");
    }

    @PostMapping("/equipment-orders/{id}/confirm")
    @Transactional
    void confirm(@PathVariable UUID id, @Valid @RequestBody Confirm c) {
        var o = desk(id);
        if (!o.get("status").equals("REQUESTED")) {
            throw moved();
        }
        var u = unit(c.unitId());
        if (!u.get("model_id").equals(o.get("model_id")) || !u.get("condition").equals("AVAILABLE")) {
            throw ApiException.conflict("UNIT_UNAVAILABLE", "That unit is not available for this item.", "Choose another unit.");
        }
        boolean regulated = (Boolean) model((UUID) o.get("model_id")).get("regulated");
        if (regulated && (c.checkNote() == null || c.checkNote().isBlank())) {
            throw ApiException.badRequest("CHECK_NEEDED", "This is a regulated device. Record what you checked before supplying it.");
        }
        // A rental that is out past its date has not come back, and a unit with later bookings cannot be sold.
        boolean purchase = o.get("kind").equals("PURCHASE");
        if (db.sql("""
                        select count(*) from equipment_order where unit_id = ? and kind = 'RENTAL' and status in ('CONFIRMED','DELIVERED')
                          and (? or (status = 'DELIVERED' and to_date < (now() at time zone 'Asia/Kolkata')::date))""")
                .params(c.unitId(), purchase).query(Integer.class).single() > 0) {
            throw ApiException.conflict("UNIT_UNAVAILABLE", "That unit is booked or overdue.", "Choose another unit.");
        }
        try {
            db.sql("update equipment_order set status = 'CONFIRMED', unit_id = ?, check_note = ? where id = ?")
                    .params(c.unitId(), c.checkNote(), id).update();
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("DOUBLE_BOOKED", "That unit is already booked for some of those days.", "Choose another unit.");
        }
        log(c.unitId(), purchase ? "RESERVED_FOR_SALE" : "BOOKED", null, CurrentUser.get().userId());
        clinicians.tell((UUID) o.get("patient_id"), "Your equipment order is confirmed.");
    }

    @PostMapping("/equipment-orders/{id}/decline")
    @Transactional
    void decline(@PathVariable UUID id, @Valid @RequestBody Reason r) {
        var o = desk(id);
        if (!List.of("REQUESTED", "CONFIRMED").contains(o.get("status")) || o.get("paid_at") != null) {
            throw ApiException.conflict("WRONG_STATE", "A paid or delivered order cannot be declined.", "Arrange a refund with the patient.");
        }
        db.sql("update equipment_order set status = 'DECLINED', inspection_note = ? where id = ?").params(r.text().trim(), id).update();
        clinicians.tell((UUID) o.get("patient_id"), "Your equipment order could not be accepted.");
    }

    @PostMapping("/equipment-orders/{id}/payment")
    @Transactional
    void paid(@PathVariable UUID id, @Valid @RequestBody Payment p) {
        var o = desk(id);
        if (db.sql("""
                        update equipment_order set paid_at = now(), payment_method = ?, payment_reference = ?
                        where id = ? and status in ('CONFIRMED','DELIVERED') and paid_at is null""")
                .params(p.method(), p.reference(), id).update() == 0) {
            throw moved();
        }
        audit.success(CurrentUser.get().userId(), "EQUIPMENT_PAYMENT_RECORDED", "EQUIPMENT_ORDER", id, null, (UUID) o.get("org_id"));
    }

    @PostMapping("/equipment-orders/{id}/delivered")
    @Transactional
    void delivered(@PathVariable UUID id) {
        var o = desk(id);
        if (!o.get("status").equals("CONFIRMED") || o.get("paid_at") == null) {
            throw ApiException.conflict("NOT_READY", "Confirm the unit and record the payment first.", "Complete those steps.");
        }
        UUID unitId = (UUID) o.get("unit_id");
        if (!unit(unitId).get("condition").equals("AVAILABLE")) {
            throw ApiException.conflict("UNIT_UNAVAILABLE", "That unit is not ready.", "Record cleaning or maintenance first.");
        }
        boolean purchase = o.get("kind").equals("PURCHASE");
        try {
            db.sql("update equipment_order set status = ? where id = ?").params(purchase ? "CLOSED" : "DELIVERED", id).update();
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("UNIT_OUT", "That unit is still with someone else.", "Record its return first.");
        }
        if (purchase) {
            db.sql("update equipment_unit set condition = 'SOLD' where id = ?").param(unitId).update();
        }
        log(unitId, purchase ? "SOLD" : "DELIVERED", null, CurrentUser.get().userId());
    }

    @PostMapping("/equipment-orders/{id}/returned")
    @Transactional
    void returned(@PathVariable UUID id) {
        var o = desk(id);
        if (!o.get("status").equals("DELIVERED") || !o.get("kind").equals("RENTAL")) {
            throw moved();
        }
        db.sql("update equipment_order set status = 'RETURNED' where id = ?").param(id).update();
        db.sql("update equipment_unit set condition = 'CLEANING' where id = ?").param(o.get("unit_id")).update();
        log((UUID) o.get("unit_id"), "RETURNED", null, CurrentUser.get().userId());
    }

    /** The deposit can only be refunded after this, less any damage. */
    @PostMapping("/equipment-orders/{id}/inspection")
    @Transactional
    void inspect(@PathVariable UUID id, @Valid @RequestBody Inspection i) {
        var o = desk(id);
        if (!o.get("status").equals("RETURNED") || o.get("damage_minor") != null) {
            throw moved();
        }
        long refund = Math.max(0, (Long) o.get("deposit_minor") - i.damage());
        db.sql("update equipment_order set damage_minor = ?, inspection_note = ?, refund_minor = ?, status = ? where id = ?")
                .params(i.damage(), i.note().trim(), refund, refund == 0 ? "CLOSED" : "RETURNED", id).update();
        log((UUID) o.get("unit_id"), "INSPECTED", i.note().trim(), CurrentUser.get().userId());
        clinicians.tell((UUID) o.get("patient_id"), "Your returned equipment was inspected. Check the deposit details.");
    }

    @PostMapping("/equipment-orders/{id}/deposit-refund")
    @Transactional
    void refund(@PathVariable UUID id, @Valid @RequestBody Refund r) {
        var o = order(id);
        UUID me = access.require((UUID) o.get("org_id"), (UUID) o.get("branch_id"), CARE_MANAGE);
        if (db.sql("""
                        update equipment_order set refunded_at = now(), refund_reference = ?, status = 'CLOSED'
                        where id = ? and status = 'RETURNED' and refund_minor > 0 and refunded_at is null""")
                .params(r.reference().trim(), id).update() == 0) {
            throw ApiException.conflict("NOT_INSPECTED", "Inspect the returned item before refunding the deposit.", "Record the inspection.");
        }
        audit.success(me, "DEPOSIT_REFUND_RECORDED", "EQUIPMENT_ORDER", id, null, (UUID) o.get("org_id"));
        clinicians.tell((UUID) o.get("patient_id"), "A deposit refund was recorded.");
    }
}
