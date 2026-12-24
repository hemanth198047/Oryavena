package com.oryavena.pharmacy;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.security.Crypto;
import com.oryavena.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

import static com.oryavena.tenancy.Permission.DISPENSE;
import static com.oryavena.tenancy.Permission.PHARMACY;

/**
 * The pharmacy's side. Stock can be managed by pharmacy administrators; anything that hands a medicine to a
 * patient needs the pharmacist role. Staff see the prescription lines, never the clinical notes.
 */
@RestController
@RequestMapping("/api/v1/dispensary")
public class DispensaryController {
    record Product(@NotBlank @Size(max = 160) String name, @NotBlank @Size(max = 160) String genericName,
                   @Size(max = 60) String strength, @NotBlank @Size(max = 40) String form,
                   @NotNull @Pattern(regexp = "OTC|PRESCRIPTION|RESTRICTED") String category,
                   @Min(0) @Max(100_000_000) long price, @Min(0) @Max(100_000) int reorderLevel) {
    }
    record Change(@Min(0) @Max(100_000_000) long price, @Min(0) @Max(100_000) int reorderLevel, boolean active) {
    }
    record Receive(@NotBlank @Size(max = 60) String batchNo, @NotNull @Future LocalDate expiresOn,
                   @Min(1) @Max(1_000_000) int quantity) {
    }
    record Adjust(@Min(-1_000_000) @Max(1_000_000) int delta, @NotBlank @Size(max = 300) String reason) {
    }
    record Reason(@NotBlank @Size(max = 300) String reason) {
    }
    record Line(@NotNull UUID productId, @Min(1) @Max(10_000) int quantity, @Size(max = 300) String note) {
    }
    record Quote(@NotEmpty @Size(max = 40) List<@Valid Line> lines) {
    }
    record Code(@NotBlank @Size(max = 100) String code) {
    }
    record Complete(@Size(max = 10) String handoverCode, boolean full) {
    }

    private final JdbcClient db;
    private final PharmacyAccess access;
    private final Stock stock;
    private final Orders orders;
    private final AuditService audit;
    private final Crypto crypto;

    public DispensaryController(JdbcClient db, PharmacyAccess access, Stock stock, Orders orders, AuditService audit,
                                Crypto crypto) {
        this.db = db;
        this.access = access;
        this.stock = stock;
        this.orders = orders;
        this.audit = audit;
        this.crypto = crypto;
    }

    @GetMapping("/pharmacies")
    List<Map<String, Object>> mine() {
        return db.sql("""
                        select distinct f.id, f.name, f.city from listed_facility f
                        join membership m on m.org_id = f.org_id and (m.branch_id is null or m.branch_id = f.branch_id)
                        where f.type = 'PHARMACY' and m.user_id = ? and m.status = 'ACTIVE'
                          and m.role in ('ORG_ADMIN','BRANCH_ADMIN','PHARMACIST') order by f.name""")
                .param(CurrentUser.get().userId()).query().listOfRows();
    }

    @GetMapping("/{fid}/products")
    List<Map<String, Object>> products(@PathVariable UUID fid) {
        access.require(fid, PHARMACY);
        return db.sql("""
                        select p.id, p.name, p.generic_name "genericName", p.strength, p.form, p.category, p.price_minor "priceMinor",
                               p.reorder_level "reorderLevel", p.active,
                               coalesce(sum(b.quantity - b.reserved) filter (where %s), 0) "available"
                        from product p left join stock_batch b on b.product_id = p.id
                        where p.facility_id = ? group by p.id order by p.name, p.strength""".formatted(Stock.USABLE))
                .param(fid).query().listOfRows();
    }

    @PostMapping("/{fid}/products")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, UUID> addProduct(@PathVariable UUID fid, @Valid @RequestBody Product p) {
        UUID me = access.require(fid, PHARMACY);
        UUID id = UUID.randomUUID();
        if (db.sql("""
                        insert into product(id, facility_id, name, generic_name, strength, form, category, price_minor, reorder_level)
                        values (?,?,?,?,?,?,?,?,?) on conflict do nothing""")
                .params(id, fid, p.name().trim(), p.genericName().trim(), p.strength() == null ? "" : p.strength().trim(),
                        p.form().trim(), p.category(), p.price(), p.reorderLevel()).update() == 0) {
            throw ApiException.conflict("DUPLICATE", "This product is already in your list.", "Edit the existing one.");
        }
        audit.success(me, "PRODUCT_ADDED", "PRODUCT", id, null, null);
        return Map.of("id", id);
    }

    @PutMapping("/{fid}/products/{id}")
    @Transactional
    void changeProduct(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Change c) {
        UUID me = access.require(fid, PHARMACY);
        if (db.sql("update product set price_minor = ?, reorder_level = ?, active = ? where id = ? and facility_id = ?")
                .params(c.price(), c.reorderLevel(), c.active(), id, fid).update() == 0) {
            throw ApiException.notFound("Product");
        }
        audit.success(me, "PRODUCT_CHANGED", "PRODUCT", id, null, null);
    }

    @PostMapping("/{fid}/products/{id}/batches")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void receive(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Receive r) {
        UUID me = access.require(fid, PHARMACY);
        // Adding to an existing batch number is allowed only with the same expiry date.
        UUID batch = db.sql("""
                        insert into stock_batch(id, product_id, batch_no, expires_on, quantity)
                        select ?, p.id, ?, ?, ? from product p where p.id = ? and p.facility_id = ?
                        on conflict (product_id, batch_no) do update set quantity = stock_batch.quantity + excluded.quantity
                          where stock_batch.expires_on = excluded.expires_on and stock_batch.recalled_at is null
                        returning id""")
                .params(UUID.randomUUID(), r.batchNo().trim(), r.expiresOn(), r.quantity(), id, fid)
                .query(UUID.class).optional().orElseThrow(() -> ApiException.conflict("BATCH_MISMATCH",
                        "That batch exists with a different expiry, is recalled, or the product is unknown.", "Check the pack."));
        movement(batch, "RECEIVE", r.quantity(), me, null);
    }

    private void movement(UUID batch, String kind, int quantity, UUID actor, String note) {
        db.sql("insert into stock_movement(batch_id, kind, quantity, actor_id, note) values (?,?,?,?,?)")
                .params(batch, kind, quantity, actor, note).update();
    }

    /** Batches with stock, with what needs attention. */
    @GetMapping("/{fid}/stock")
    List<Map<String, Object>> batches(@PathVariable UUID fid) {
        access.require(fid, PHARMACY);
        return db.sql("""
                        select b.id, p.name, p.strength, b.batch_no "batchNo", b.expires_on "expiresOn", b.quantity, b.reserved,
                               case when b.recalled_at is not null then 'RECALLED'
                                    when b.expires_on <= current_date then 'EXPIRED'
                                    when b.expires_on <= current_date + 90 then 'EXPIRING'
                                    when p.reorder_level > 0 and (select coalesce(sum(b2.quantity - b2.reserved), 0) from stock_batch b2
                                         where b2.product_id = p.id and b2.recalled_at is null and b2.expires_on > current_date)
                                         <= p.reorder_level then 'LOW' end "alert"
                        from stock_batch b join product p on p.id = b.product_id
                        where p.facility_id = ? and b.quantity > 0 order by b.expires_on limit 500""")
                .param(fid).query().listOfRows();
    }

    @PostMapping("/{fid}/batches/{id}/adjust")
    @Transactional
    void adjust(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Adjust a) {
        UUID me = access.require(fid, PHARMACY);
        if (db.sql("""
                        update stock_batch b set quantity = b.quantity + ? from product p
                        where b.id = ? and p.id = b.product_id and p.facility_id = ? and b.quantity + ? >= b.reserved""")
                .params(a.delta(), id, fid, a.delta()).update() == 0) {
            throw ApiException.conflict("BELOW_RESERVED", "Stock cannot go below what is reserved for orders.", "Check orders first.");
        }
        movement(id, "ADJUST", a.delta(), me, a.reason());
        audit.success(me, "STOCK_ADJUSTED", "BATCH", id, null, null);
    }

    /** Stops the batch being dispensed and tells everyone who received some. */
    @PostMapping("/{fid}/batches/{id}/recall")
    @Transactional
    Map<String, Integer> recall(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Reason r) {
        UUID me = access.require(fid, PHARMACY);
        var name = db.sql("""
                        update stock_batch b set recalled_at = now(), recall_reason = ? from product p
                        where b.id = ? and p.id = b.product_id and p.facility_id = ? and b.recalled_at is null
                        returning p.name || ', batch ' || b.batch_no""")
                .params(r.reason(), id, fid).query(String.class).optional()
                .orElseThrow(() -> ApiException.conflict("NOT_RECALLABLE", "This batch is unknown or already recalled.", "Refresh."));
        movement(id, "RECALL", 0, me, r.reason());
        List<UUID> patients = db.sql("""
                        select distinct o.patient_id from order_reservation x join pharmacy_order o on o.id = x.order_id
                        where x.batch_id = ? and o.status = 'COMPLETED'""").param(id).query(UUID.class).list();
        patients.forEach(p -> orders.tellPatient(p, "Recall: " + name + ". Stop using it and contact the pharmacy"));
        audit.success(me, "BATCH_RECALLED", "BATCH", id, null, null);
        return Map.of("patientsTold", patients.size());
    }

    @GetMapping("/{fid}/movements")
    List<Map<String, Object>> movements(@PathVariable UUID fid) {
        access.require(fid, PHARMACY);
        return db.sql("""
                        select m.id, m.at, m.kind, m.quantity, m.note, p.name, b.batch_no "batchNo", u.display_name "by"
                        from stock_movement m join stock_batch b on b.id = m.batch_id join product p on p.id = b.product_id
                        join app_user u on u.id = m.actor_id where p.facility_id = ? order by m.id desc limit 200""")
                .param(fid).query().listOfRows();
    }

    @GetMapping("/{fid}/orders")
    List<Map<String, Object>> orderList(@PathVariable UUID fid) {
        UUID me = access.require(fid, DISPENSE);
        var list = db.sql("""
                        select o.id, o.status, o.delivery, o.address, o.total_minor "totalMinor", o.created_at "createdAt",
                               o.at_counter "atCounter", t.full_name "patient", o.prescription_id "prescriptionId",
                               d.display_name "doctor", d.registration_number "registrationNumber"
                        from pharmacy_order o join patient t on t.id = o.patient_id
                        left join prescription r on r.id = o.prescription_id left join practitioner d on d.id = r.practitioner_id
                        where o.facility_id = ? order by (o.status in ('COMPLETED','REJECTED','CANCELLED')), o.created_at desc
                        limit 100""").param(fid).query().listOfRows();
        list.forEach(o -> {
            o.put("lines", orders.lines((UUID) o.get("id")));
            if (o.get("address") != null) {
                o.put("address", new String(crypto.decrypt((byte[]) o.get("address")), StandardCharsets.UTF_8));
            }
            if (o.get("prescriptionId") != null) {
                o.put("prescribed", db.sql("""
                                select medicine, strength, dose, frequency, duration, instructions from prescription_item
                                where prescription_id = ? order by position""").param(o.get("prescriptionId")).query().listOfRows());
            }
        });
        audit.success(me, "PHARMACY_ORDERS_VIEWED", "FACILITY", fid, null, null);
        return list;
    }

    /** A customer at the counter shows their prescription code. */
    @PostMapping("/{fid}/orders/by-code")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, UUID> byCode(@PathVariable UUID fid, @Valid @RequestBody Code body) {
        UUID me = access.require(fid, DISPENSE);
        var rx = db.sql("""
                        select id, patient_id from prescription where verification_code = ? and status = 'ISSUED'
                          and dispense_status <> 'FULL' for update""").param(body.code().trim()).query().listOfRows()
                .stream().findFirst().orElseThrow(() -> ApiException.conflict("NOT_DISPENSABLE",
                        "No prescription that can be dispensed has this code.", "It may be cancelled or already dispensed."));
        UUID id = UUID.randomUUID();
        if (db.sql("""
                        insert into pharmacy_order(id, facility_id, patient_id, prescription_id, at_counter, status, created_by,
                          idempotency_key) values (?,?,?,?,true,'REQUESTED',?,?) on conflict do nothing""")
                .params(id, fid, rx.get("patient_id"), rx.get("id"), me, id.toString()).update() == 0) {
            throw ApiException.conflict("ORDER_OPEN", "An order for this prescription is already open.",
                    "The customer can cancel it first.");
        }
        audit.success(me, "PRESCRIPTION_PRESENTED", "PHARMACY_ORDER", id, null, null);
        return Map.of("id", id);
    }

    /** The order being worked on, locked. Any prescription behind it must still be valid. */
    private Map<String, Object> order(UUID fid, UUID id, String... from) {
        var o = db.sql("select * from pharmacy_order where id = ? and facility_id = ? for update").params(id, fid)
                .query().listOfRows().stream().findFirst().orElseThrow(() -> ApiException.notFound("Order"));
        if (!Arrays.asList(from).contains((String) o.get("status"))) {
            throw ApiException.conflict("NOT_ALLOWED_NOW", "That step does not apply to this order now.", "Refresh the list.");
        }
        return o;
    }

    private void requireValidPrescription(Map<String, Object> order) {
        Object rx = order.get("prescription_id");
        if (rx != null && db.sql("select count(*) from prescription where id = ? and status = 'ISSUED' and dispense_status <> 'FULL'")
                .param(rx).query(Integer.class).single() == 0) {
            throw ApiException.conflict("NOT_DISPENSABLE", "The prescription is cancelled or already dispensed.", "Do not dispense.");
        }
    }

    private void move(UUID id, String status, String reason) {
        db.sql("update pharmacy_order set status = ?, status_reason = ?, updated_at = now() where id = ?")
                .params(status, reason, id).update();
    }

    /**
     * Prices come from the catalogue. A product whose name does not appear in the prescription is marked as a
     * substitute and needs an explanation; the customer must accept the quote before anything is reserved.
     */
    @PostMapping("/{fid}/orders/{id}/quote")
    @Transactional
    void quote(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Quote q) {
        UUID me = access.require(fid, DISPENSE);
        var o = order(fid, id, "REQUESTED", "QUOTED");
        requireValidPrescription(o);
        Object rx = o.get("prescription_id");
        db.sql("delete from order_line where order_id = ?").param(id).update();
        for (Line line : q.lines()) {
            var p = db.sql("select name, generic_name, category, price_minor from product where id = ? and facility_id = ? and active")
                    .params(line.productId(), fid).query().listOfRows().stream().findFirst()
                    .orElseThrow(() -> ApiException.notFound("Product"));
            String category = (String) p.get("category");
            if (category.equals("RESTRICTED")) {
                throw ApiException.conflict("RESTRICTED", p.get("name") + " cannot be supplied through Oryavena.",
                        "Handle it under your own legal process.");
            }
            if (rx == null && !category.equals("OTC")) {
                throw ApiException.conflict("PRESCRIPTION_NEEDED", p.get("name") + " needs a prescription.", "Remove it.");
            }
            boolean substitute = rx != null && db.sql("""
                            select count(*) from prescription_item where prescription_id = ?
                              and (strpos(lower(medicine), lower(?)) > 0 or strpos(lower(medicine), lower(?)) > 0)""")
                    .params(rx, p.get("name"), p.get("generic_name")).query(Integer.class).single() == 0;
            if (substitute && (line.note() == null || line.note().isBlank())) {
                throw ApiException.badRequest("EXPLAIN_SUBSTITUTE", "Explain why " + p.get("name") + " is offered instead.");
            }
            db.sql("""
                            insert into order_line(order_id, product_id, quantity, unit_price_minor, substitute, note)
                            values (?,?,?,?,?,?)""")
                    .params(id, line.productId(), line.quantity(), p.get("price_minor"), substitute, line.note()).update();
        }
        db.sql("update pharmacy_order set total_minor = (select sum(quantity * unit_price_minor) from order_line where order_id = ?) where id = ?")
                .params(id, id).update();
        if ((Boolean) o.get("at_counter")) {
            // The customer is at the counter and agrees there.
            stock.reserve(id);
            move(id, "CONFIRMED", null);
        } else {
            move(id, "QUOTED", null);
            orders.tellPatient((UUID) o.get("patient_id"), "A pharmacy sent you a price to confirm");
        }
        audit.success(me, "ORDER_QUOTED", "PHARMACY_ORDER", id, null, null);
    }

    @PostMapping("/{fid}/orders/{id}/reject")
    @Transactional
    void reject(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Reason r) {
        UUID me = access.require(fid, DISPENSE);
        var o = order(fid, id, "REQUESTED", "QUOTED", "CONFIRMED", "READY");
        stock.release(id);
        move(id, "REJECTED", r.reason());
        orders.tellPatient((UUID) o.get("patient_id"), "A pharmacy could not fill your order. You can ask another");
        audit.success(me, "ORDER_REJECTED", "PHARMACY_ORDER", id, null, null);
    }

    /** ready, then either dispatch or complete. */
    @PostMapping("/{fid}/orders/{id}/ready")
    @Transactional
    void ready(@PathVariable UUID fid, @PathVariable UUID id) {
        access.require(fid, DISPENSE);
        var o = order(fid, id, "CONFIRMED");
        requireValidPrescription(o);
        move(id, "READY", null);
        orders.tellPatient((UUID) o.get("patient_id"), (Boolean) o.get("delivery") ? "Your order is packed" : "Your order is ready to collect");
    }

    @PostMapping("/{fid}/orders/{id}/dispatch")
    @Transactional
    void dispatch(@PathVariable UUID fid, @PathVariable UUID id) {
        access.require(fid, DISPENSE);
        var o = order(fid, id, "READY");
        requireValidPrescription(o);
        if (!(Boolean) o.get("delivery")) {
            throw ApiException.conflict("NOT_DELIVERY", "This order is for collection.", "Hand it over instead.");
        }
        move(id, "OUT_FOR_DELIVERY", null);
        orders.tellPatient((UUID) o.get("patient_id"), "Your order is on the way. Give the code only when you receive it");
    }

    /** Stock leaves only here. A delivery needs the code the customer holds. */
    @PostMapping("/{fid}/orders/{id}/complete")
    @Transactional
    void complete(@PathVariable UUID fid, @PathVariable UUID id, @Valid @RequestBody Complete body) {
        UUID me = access.require(fid, DISPENSE);
        var o = order(fid, id, "READY", "OUT_FOR_DELIVERY");
        requireValidPrescription(o);
        if ((Boolean) o.get("delivery")) {
            if (!"OUT_FOR_DELIVERY".equals(o.get("status")) || body.handoverCode() == null
                    || !body.handoverCode().trim().equals(o.get("handover_code"))) {
                throw ApiException.badRequest("HANDOVER_CODE", "Dispatch first, then enter the customer's delivery code.");
            }
        }
        stock.consume(id, me);
        move(id, "COMPLETED", null);
        if (o.get("prescription_id") != null) {
            db.sql("update prescription set dispense_status = ? where id = ?")
                    .params(body.full() ? "FULL" : "PARTIAL", o.get("prescription_id")).update();
        }
        orders.tellPatient((UUID) o.get("patient_id"), "Your medicines were handed over");
        audit.success(me, "ORDER_DISPENSED", "PHARMACY_ORDER", id, null, null);
    }
}
