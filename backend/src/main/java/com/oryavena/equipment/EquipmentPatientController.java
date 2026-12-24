package com.oryavena.equipment;

import com.oryavena.common.ApiException;
import com.oryavena.notification.Notifications;
import com.oryavena.patient.PatientAccess;
import com.oryavena.patient.Scope;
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
import java.sql.Date;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Patients: browse, rent or buy, extend and cancel. */
@RestController
@RequestMapping("/api/v1")
public class EquipmentPatientController {
    static final int MAX_DAYS = 365;

    record Order(@NotNull UUID modelId, @NotNull @Pattern(regexp = "RENTAL|PURCHASE") String kind, LocalDate from, LocalDate to,
                 @NotBlank @Size(max = 500) String address) {
    }
    record Extend(@NotNull LocalDate to) {
    }

    private final JdbcClient db;
    private final PatientAccess patients;
    private final Crypto crypto;
    private final Notifications notifications;

    public EquipmentPatientController(JdbcClient db, PatientAccess patients, Crypto crypto, Notifications notifications) {
        this.db = db;
        this.patients = patients;
        this.crypto = crypto;
        this.notifications = notifications;
    }

    private static LocalDate today() {
        return LocalDate.now(ZoneId.of("Asia/Kolkata"));
    }

    /** Availability is a count at this moment; the supplier confirms the actual unit. */
    @GetMapping("/care/equipment")
    List<Map<String, Object>> catalogue(@RequestParam(required = false) String city) {
        return db.sql("""
                        select m.id, m.name, m.category, m.description, m.daily_rent_minor "dailyRentMinor", m.sale_price_minor "salePriceMinor",
                               m.deposit_minor "depositMinor", m.delivery_fee_minor "deliveryFeeMinor", m.regulated, o.name "provider", b.city,
                               (select count(*) from equipment_unit u where u.model_id = m.id and u.condition = 'AVAILABLE'
                                  and not exists (select 1 from equipment_order x where x.unit_id = u.id and x.status in ('CONFIRMED','DELIVERED'))) "free",
                               now() "checkedAt"
                        from equipment_model m join organization o on o.id = m.org_id join branch b on b.id = m.branch_id
                        where m.active and o.status = 'ACTIVE' and b.active and (cast(:city as text) is null or lower(b.city) = lower(:city))
                        order by m.name limit 100""")
                .param("city", city == null || city.isBlank() ? null : city.trim()).query().listOfRows();
    }

    @PostMapping("/patients/{pid}/equipment-orders")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void order(@PathVariable UUID pid, @Valid @RequestBody Order r) {
        patients.write(pid, Scope.APPOINTMENTS);
        var m = db.sql("""
                        select m.* from equipment_model m join organization o on o.id = m.org_id
                        where m.id = ? and m.active and o.status = 'ACTIVE'""").param(r.modelId()).query().listOfRows()
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Item"));
        boolean rental = r.kind().equals("RENTAL");
        LocalDate from = rental ? r.from() : today(), to = rental ? r.to() : today();
        if (from == null || to == null || from.isBefore(today()) || to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= MAX_DAYS) {
            throw ApiException.badRequest("BAD_DATES", "Choose rental dates from today, up to a year.");
        }
        Long price = (Long) m.get(rental ? "daily_rent_minor" : "sale_price_minor");
        if (price == null) {
            throw ApiException.badRequest("NOT_OFFERED", rental ? "This item is not rented out." : "This item is not sold.");
        }
        long charge = rental ? price * (ChronoUnit.DAYS.between(from, to) + 1) : price;
        db.sql("""
                        insert into equipment_order(id, model_id, org_id, branch_id, patient_id, kind, from_date, to_date, address,
                          charge_minor, deposit_minor, delivery_minor, created_by) values (?,?,?,?,?,?,?,?,?,?,?,?,?)""")
                .params(UUID.randomUUID(), r.modelId(), m.get("org_id"), m.get("branch_id"), pid, r.kind(), Date.valueOf(from), Date.valueOf(to),
                        crypto.encrypt(r.address().trim().getBytes(StandardCharsets.UTF_8)), charge, rental ? m.get("deposit_minor") : 0L,
                        m.get("delivery_fee_minor"), CurrentUser.get().userId()).update();
        db.sql("""
                        select distinct user_id from membership where org_id = ? and status = 'ACTIVE' and role in ('ORG_ADMIN','BRANCH_ADMIN','RECEPTIONIST')
                          and (branch_id is null or branch_id = ?)""").params(m.get("org_id"), m.get("branch_id")).query(UUID.class).list()
                .forEach(u -> notifications.send(u, "A new equipment order is waiting.", "/care-desk"));
    }

    @GetMapping("/patients/{pid}/equipment-orders")
    List<Map<String, Object>> mine(@PathVariable UUID pid) {
        patients.read(pid, Scope.APPOINTMENTS);
        return db.sql("""
                        select o.id, m.name "item", g.name "provider", o.kind, o.from_date::text "fromDate", o.to_date::text "toDate", o.status,
                               o.charge_minor "chargeMinor", o.deposit_minor "depositMinor", o.delivery_minor "deliveryMinor", o.paid_at "paidAt",
                               o.damage_minor "damageMinor", o.refund_minor "refundMinor", o.refunded_at "refundedAt", o.inspection_note "note", u.serial
                        from equipment_order o join equipment_model m on m.id = o.model_id join organization g on g.id = o.org_id
                        left join equipment_unit u on u.id = o.unit_id where o.patient_id = ? order by o.created_at desc""")
                .param(pid).query().listOfRows();
    }

    /** The extra days are added to the charge; the supplier collects the difference. */
    @PostMapping("/patients/{pid}/equipment-orders/{id}/extend")
    @Transactional
    void extend(@PathVariable UUID pid, @PathVariable UUID id, @Valid @RequestBody Extend e) {
        patients.write(pid, Scope.APPOINTMENTS);
        var o = db.sql("""
                        select o.from_date, o.to_date, m.daily_rent_minor from equipment_order o join equipment_model m on m.id = o.model_id
                        where o.id = ? and o.patient_id = ? and o.kind = 'RENTAL' and o.status in ('REQUESTED','CONFIRMED','DELIVERED')
                        for update of o""").params(id, pid).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> ApiException.conflict("WRONG_STATE", "That rental cannot be extended.", "Refresh the list."));
        LocalDate from = ((Date) o.get("from_date")).toLocalDate(), to = ((Date) o.get("to_date")).toLocalDate();
        if (!e.to().isAfter(to) || ChronoUnit.DAYS.between(from, e.to()) >= MAX_DAYS) {
            throw ApiException.badRequest("BAD_DATES", "Choose a later return date.");
        }
        long extra = (Long) o.get("daily_rent_minor") * ChronoUnit.DAYS.between(to, e.to());
        try {
            db.sql("update equipment_order set to_date = ?, charge_minor = charge_minor + ? where id = ?")
                    .params(Date.valueOf(e.to()), extra, id).update();
        } catch (DataIntegrityViolationException ex) {
            throw ApiException.conflict("DOUBLE_BOOKED", "That unit is booked by someone else after your dates.", "Ask the supplier for another unit.");
        }
    }

    @PostMapping("/patients/{pid}/equipment-orders/{id}/cancel")
    void cancel(@PathVariable UUID pid, @PathVariable UUID id) {
        patients.write(pid, Scope.APPOINTMENTS);
        if (db.sql("""
                        update equipment_order set status = 'CANCELLED' where id = ? and patient_id = ?
                          and status in ('REQUESTED','CONFIRMED') and paid_at is null""").params(id, pid).update() == 0) {
            throw ApiException.conflict("WRONG_STATE", "A paid or delivered order cannot be cancelled here.", "Call the supplier.");
        }
    }
}
