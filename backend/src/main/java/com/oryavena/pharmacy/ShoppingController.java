package com.oryavena.pharmacy;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.patient.PatientAccess;
import com.oryavena.patient.Scope;
import com.oryavena.security.Crypto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.*;

/** The customer's side. Stock levels are never published, only whether something is available. */
@RestController
@RequestMapping("/api/v1")
public class ShoppingController {
    record Find(@NotBlank @Size(min = 3, max = 100) String q) {
    }
    record Order(@NotNull UUID facilityId, UUID prescriptionId, boolean delivery, @Size(max = 500) String address,
                 @NotBlank @Size(max = 60) String idempotencyKey,
                 @Size(max = 20) List<@Valid Wanted> items) {
    }
    record Wanted(@NotNull UUID productId, @Min(1) @Max(20) int quantity) {
    }

    private static final String IN_STOCK = "exists (select 1 from stock_batch b where b.product_id = p.id and " + Stock.USABLE
            + " and b.quantity > b.reserved)";

    private final JdbcClient db;
    private final PatientAccess access;
    private final Orders orders;
    private final Stock stock;
    private final Crypto crypto;
    private final AuditService audit;

    public ShoppingController(JdbcClient db, PatientAccess access, Orders orders, Stock stock, Crypto crypto, AuditService audit) {
        this.db = db;
        this.access = access;
        this.orders = orders;
        this.stock = stock;
        this.crypto = crypto;
        this.audit = audit;
    }

    /** A POST so medicine names stay out of addresses and logs. */
    @PostMapping("/public/search/medicines")
    List<Map<String, Object>> medicines(@Valid @RequestBody Find f) {
        return db.sql("""
                        select p.id "productId", p.name, p.generic_name "genericName", p.strength, p.form, p.category,
                               p.price_minor "priceMinor", f.id "facilityId", f.name "facility", f.city, f.phone
                        from product p join listed_facility f on f.id = p.facility_id
                        where f.type = 'PHARMACY' and p.active and p.category <> 'RESTRICTED'
                          and (strpos(lower(p.name), lower(:q)) > 0 or strpos(lower(p.generic_name), lower(:q)) > 0)
                          and %s order by f.city, f.name, p.name limit 100""".formatted(IN_STOCK))
                .param("q", f.q().trim()).query().listOfRows();
    }

    /** Which pharmacies appear to stock what was prescribed. The pharmacist confirms. */
    @GetMapping("/patients/{patientId}/prescriptions/{rxId}/pharmacies")
    List<Map<String, Object>> pharmacies(@PathVariable UUID patientId, @PathVariable UUID rxId) {
        var who = access.read(patientId, Scope.HEALTH);
        requirePrescription(patientId, rxId, who.seesConfidential());
        return db.sql("""
                        select f.id, f.name, f.city, f.phone,
                               (select count(*) from prescription_item i where i.prescription_id = :rx and exists (
                                  select 1 from product p where p.facility_id = f.id and p.active and p.category <> 'RESTRICTED'
                                    and (strpos(lower(i.medicine), lower(p.name)) > 0 or strpos(lower(i.medicine), lower(p.generic_name)) > 0)
                                    and %s)) "matched",
                               (select count(*) from prescription_item i where i.prescription_id = :rx) "items"
                        from listed_facility f where f.type = 'PHARMACY' order by "matched" desc, f.city, f.name limit 50"""
                        .formatted(IN_STOCK))
                .param("rx", rxId).query().listOfRows();
    }

    private void requirePrescription(UUID patientId, UUID rxId, boolean seesConfidential) {
        if (db.sql("""
                        select count(*) from prescription r join encounter e on e.id = r.encounter_id
                        where r.id = ? and r.patient_id = ? and r.status = 'ISSUED' and r.dispense_status <> 'FULL'
                          and (? or not e.confidential)""").params(rxId, patientId, seesConfidential)
                .query(Integer.class).single() == 0) {
            throw ApiException.conflict("NOT_DISPENSABLE", "This prescription cannot be ordered.",
                    "It may be cancelled or already dispensed.");
        }
    }

    @PostMapping("/patients/{patientId}/pharmacy-orders")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, UUID> order(@PathVariable UUID patientId, @Valid @RequestBody Order body) {
        var who = access.write(patientId, Scope.HEALTH);
        var repeat = db.sql("select id from pharmacy_order where created_by = ? and idempotency_key = ? and patient_id = ?")
                .params(who.userId(), body.idempotencyKey(), patientId).query(UUID.class).optional();
        if (repeat.isPresent()) {
            return Map.of("id", repeat.get());
        }
        if (db.sql("select count(*) from listed_facility where id = ? and type = 'PHARMACY'").param(body.facilityId())
                .query(Integer.class).single() == 0) {
            throw ApiException.notFound("Pharmacy");
        }
        boolean counterItems = body.items() != null && !body.items().isEmpty();
        if ((body.prescriptionId() == null) != counterItems) {
            throw ApiException.badRequest("ORDER", "Order either a prescription or over-the-counter items.");
        }
        if (body.prescriptionId() != null) {
            requirePrescription(patientId, body.prescriptionId(), who.seesConfidential());
        }
        if (body.delivery() && (body.address() == null || body.address().strip().length() < 8)) {
            throw ApiException.badRequest("ADDRESS", "Give the full delivery address.");
        }
        UUID id = UUID.randomUUID();
        if (db.sql("""
                        insert into pharmacy_order(id, facility_id, patient_id, prescription_id, status, delivery, address,
                          handover_code, created_by, idempotency_key) values (?,?,?,?,'REQUESTED',?,?,?,?,?) on conflict do nothing""")
                .params(id, body.facilityId(), patientId, body.prescriptionId(), body.delivery(),
                        body.delivery() ? crypto.encrypt(body.address().strip().getBytes(StandardCharsets.UTF_8)) : null,
                        body.delivery() ? Crypto.sixDigitCode() : null, who.userId(), body.idempotencyKey()).update() == 0) {
            throw ApiException.conflict("ORDER_OPEN", "An order for this prescription is already open.", "Cancel it first.");
        }
        if (counterItems) {
            for (Wanted w : body.items()) {
                if (db.sql("""
                                insert into order_line(order_id, product_id, quantity, unit_price_minor)
                                select ?, id, ?, price_minor from product where id = ? and facility_id = ? and active and category = 'OTC'
                                on conflict do nothing""").params(id, w.quantity(), w.productId(), body.facilityId()).update() == 0) {
                    throw ApiException.badRequest("NOT_OTC", "Only over-the-counter products can be ordered without a prescription.");
                }
            }
        }
        orders.tellPharmacy(body.facilityId(), "A new order is waiting");
        audit.success(who.userId(), "PHARMACY_ORDER_PLACED", "PHARMACY_ORDER", id, who.subjectUserId(), null);
        return Map.of("id", id);
    }

    @GetMapping("/patients/{patientId}/pharmacy-orders")
    List<Map<String, Object>> list(@PathVariable UUID patientId) {
        var who = access.read(patientId, Scope.HEALTH);
        var list = db.sql("""
                        select o.id, o.status, o.status_reason "reason", o.delivery, o.total_minor "totalMinor", o.created_at "createdAt",
                               case when o.status not in ('COMPLETED','REJECTED','CANCELLED') then o.handover_code end "handoverCode",
                               f.name "facility", f.phone, o.prescription_id is not null "prescription"
                        from pharmacy_order o join facility f on f.id = o.facility_id
                        left join prescription r on r.id = o.prescription_id left join encounter e on e.id = r.encounter_id
                        where o.patient_id = ? and (? or e.confidential is not true) order by o.created_at desc limit 50""")
                .params(patientId, who.seesConfidential()).query().listOfRows();
        list.forEach(o -> o.put("lines", orders.lines((UUID) o.get("id"))));
        return list;
    }

    /** Accepting reserves the stock, earliest expiry first. */
    @PostMapping("/patients/{patientId}/pharmacy-orders/{id}/confirm")
    @Transactional
    void confirm(@PathVariable UUID patientId, @PathVariable UUID id) {
        var who = access.write(patientId, Scope.HEALTH);
        var facility = db.sql("""
                        update pharmacy_order set status = 'CONFIRMED', updated_at = now()
                        where id = ? and patient_id = ? and status = 'QUOTED' returning facility_id""")
                .params(id, patientId).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.conflict("NOT_QUOTED", "There is no price waiting to be accepted.", "Refresh."));
        stock.reserve(id);
        orders.tellPharmacy(facility, "A customer accepted a price");
        audit.success(who.userId(), "QUOTE_ACCEPTED", "PHARMACY_ORDER", id, who.subjectUserId(), null);
    }

    @PostMapping("/patients/{patientId}/pharmacy-orders/{id}/cancel")
    @Transactional
    void cancel(@PathVariable UUID patientId, @PathVariable UUID id) {
        var who = access.write(patientId, Scope.HEALTH);
        var facility = db.sql("""
                        update pharmacy_order set status = 'CANCELLED', status_reason = 'Cancelled by the customer', updated_at = now()
                        where id = ? and patient_id = ? and status in ('REQUESTED','QUOTED','CONFIRMED','READY')
                        returning facility_id""").params(id, patientId).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.conflict("NOT_CANCELLABLE", "This order can no longer be cancelled.", "Call the pharmacy."));
        stock.release(id);
        orders.tellPharmacy(facility, "A customer cancelled an order");
        audit.success(who.userId(), "PHARMACY_ORDER_CANCELLED", "PHARMACY_ORDER", id, who.subjectUserId(), null);
    }
}
