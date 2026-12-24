package com.oryavena.scheduling;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.security.Crypto;
import com.oryavena.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/**
 * Doctor and front-desk worklists. A caller may work on a doctor-at-facility link if they are that doctor, or
 * administrator or receptionist of the facility's organization (branch staff: their branch only).
 * Visit reasons are shown to the doctor only.
 */
@RestController
@RequestMapping("/api/v1/provider")
public class ProviderController {
    record Rule(@Min(1) @Max(7) int dayOfWeek, @NotNull LocalTime start, @NotNull LocalTime end, @Min(5) @Max(180) int slotMinutes) {
    }
    record Leave(@NotNull @FutureOrPresent LocalDate from, @NotNull LocalDate to, boolean cancelBookings) {
    }
    record WalkIn(@NotBlank @Size(max = 120) String name) {
    }
    record Delay(@NotNull LocalDate day, @Min(0) @Max(480) int minutes) {
    }
    record Reason(@NotBlank @Size(max = 300) String reason) {
    }
    record Link(@NotBlank @Size(max = 500) @Pattern(regexp = "https://\\S+") String url) {
    }
    record Received(@NotNull @Pattern(regexp = "CASH|UPI_AT_CLINIC|CARD_AT_CLINIC") String method) {
    }

    private static final String MINE = """
            select a.id, p.display_name "doctor", f.name "facility", (p.user_id = :me) "isDoctor"
            from affiliation a join practitioner p on p.id = a.practitioner_id join facility f on f.id = a.facility_id
            join organization o on o.id = f.org_id
            where a.status = 'ACTIVE' and (p.user_id = :me or (o.status = 'ACTIVE' and exists (
                select 1 from membership m where m.org_id = f.org_id and m.user_id = :me and m.status = 'ACTIVE'
                  and m.role in ('ORG_ADMIN','BRANCH_ADMIN','RECEPTIONIST') and (m.branch_id is null or m.branch_id = f.branch_id))))""";

    private final JdbcClient db;
    private final Appointments appointments;
    private final AuditService audit;

    private final Crypto crypto;

    public ProviderController(JdbcClient db, Appointments appointments, AuditService audit, Crypto crypto) {
        this.crypto = crypto;
        this.db = db;
        this.appointments = appointments;
        this.audit = audit;
    }

    @GetMapping("/worklists")
    List<Map<String, Object>> worklists() {
        return db.sql(MINE + " order by f.name, p.display_name").param("me", CurrentUser.get().userId()).query().listOfRows();
    }

    private boolean require(UUID affiliationId) {
        UUID me = CurrentUser.get().userId();
        var row = db.sql(MINE + " and a.id = :a").param("me", me).param("a", affiliationId).query().listOfRows();
        if (row.isEmpty()) {
            audit.denied(me, "WORKLIST_ACCESS", "AFFILIATION", affiliationId, null, null);
            throw ApiException.forbidden();
        }
        return (Boolean) row.getFirst().get("isDoctor");
    }

    @GetMapping("/affiliations/{id}/rules")
    List<Map<String, Object>> rules(@PathVariable UUID id) {
        require(id);
        return db.sql("""
                        select id, day_of_week "dayOfWeek", start_time "start", end_time "end", slot_minutes "slotMinutes"
                        from availability_rule where affiliation_id = ? and removed_at is null order by 2, 3""")
                .param(id).query().listOfRows();
    }

    @PostMapping("/affiliations/{id}/rules")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void addRule(@PathVariable UUID id, @Valid @RequestBody Rule r) {
        require(id);
        if (!r.end().isAfter(r.start())) {
            throw ApiException.badRequest("TIMES", "The end time must be after the start time.");
        }
        UUID rule = UUID.randomUUID();
        db.sql("insert into availability_rule(id, affiliation_id, day_of_week, start_time, end_time, slot_minutes) values (?,?,?,?,?,?)")
                .params(rule, id, r.dayOfWeek(), r.start(), r.end(), r.slotMinutes()).update();
        audit.success(CurrentUser.get().userId(), "SCHEDULE_ADDED", "AVAILABILITY_RULE", rule, null, null);
    }

    /** Stops new bookings in these hours; existing bookings are unaffected. */
    @DeleteMapping("/affiliations/{id}/rules/{ruleId}")
    @Transactional
    void removeRule(@PathVariable UUID id, @PathVariable UUID ruleId) {
        require(id);
        if (db.sql("update availability_rule set removed_at = now() where id = ? and affiliation_id = ? and removed_at is null")
                .params(ruleId, id).update() == 1) {
            audit.success(CurrentUser.get().userId(), "SCHEDULE_REMOVED", "AVAILABILITY_RULE", ruleId, null, null);
        }
    }

    @GetMapping("/leave")
    List<Map<String, Object>> leave() {
        return db.sql("""
                        select l.id, l.starts_on "from", l.ends_on "to" from schedule_leave l
                        join practitioner p on p.id = l.practitioner_id
                        where p.user_id = ? and l.removed_at is null and l.ends_on >= current_date order by l.starts_on""")
                .param(CurrentUser.get().userId()).query().listOfRows();
    }

    /** Leave never silently strands patients: existing bookings must be cancelled, with notice, to proceed. */
    @PostMapping("/leave")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void addLeave(@Valid @RequestBody Leave l) {
        UUID me = CurrentUser.get().userId();
        UUID doctor = db.sql("select id from practitioner where user_id = ?").param(me).query(UUID.class).optional()
                .orElseThrow(ApiException::forbidden);
        if (l.to().isBefore(l.from())) {
            throw ApiException.badRequest("DATES", "The end date is before the start date.");
        }
        List<UUID> booked = db.sql("""
                        select id from appointment where practitioner_id = ? and status in ('BOOKED','CHECKED_IN')
                          and ends_at > now() and (starts_at at time zone 'Asia/Kolkata')::date between ? and ?""")
                .params(doctor, l.from(), l.to()).query(UUID.class).list();
        if (!booked.isEmpty() && !l.cancelBookings()) {
            throw ApiException.conflict("BOOKINGS_EXIST", booked.size() + " appointment(s) fall in this period.",
                    "Choose \"cancel and notify those patients\", or pick other dates.");
        }
        booked.forEach(a -> appointments.cancel(a, me, "PROVIDER", "Doctor is away"));
        UUID id = UUID.randomUUID();
        db.sql("insert into schedule_leave(id, practitioner_id, starts_on, ends_on) values (?,?,?,?)")
                .params(id, doctor, l.from(), l.to()).update();
        audit.success(me, "LEAVE_ADDED", "LEAVE", id, me, null);
    }

    @DeleteMapping("/leave/{id}")
    void removeLeave(@PathVariable UUID id) {
        db.sql("""
                        update schedule_leave l set removed_at = now() from practitioner p
                        where l.id = ? and p.id = l.practitioner_id and p.user_id = ?""")
                .params(id, CurrentUser.get().userId()).update();
    }

    @GetMapping("/affiliations/{id}/queue")
    List<Map<String, Object>> queue(@PathVariable UUID id,
                                    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        boolean doctor = require(id);
        audit.success(CurrentUser.get().userId(), "QUEUE_VIEWED", "AFFILIATION", id, null, null);
        var rows = db.sql("""
                        select a.id, coalesce(p.full_name, a.walk_in_name) "patient", a.starts_at "startsAt", a.status,
                               a.token, a.walk_in "walkIn", case when ? then a.reason end "reason", a.mode,
                               a.visit_detail "visitDetail", a.meeting_url "meetingUrl", a.fee_minor "feeMinor",
                               a.on_the_way_at is not null "onTheWay",
                               (select status from payment y where y.appointment_id = a.id and y.status <> 'FAILED'
                                 order by created_at desc limit 1) "paymentStatus"
                        from appointment a left join patient p on p.id = a.patient_id
                        where a.affiliation_id = ? and (a.starts_at at time zone 'Asia/Kolkata')::date = ?
                        order by (a.status = 'IN_CONSULTATION') desc, (a.status = 'CHECKED_IN') desc, a.token, a.starts_at""")
                .params(doctor, id, date).query().listOfRows();
        rows.forEach(r -> {
            if (r.get("visitDetail") != null) {
                r.put("visitDetail", new String(crypto.decrypt((byte[]) r.get("visitDetail")), StandardCharsets.UTF_8));
            }
        });
        return rows;
    }

    /** The doctor pastes a link from the video service they use; no video runs inside Oryavena. */
    @PutMapping("/appointments/{id}/meeting-link")
    @Transactional
    void meetingLink(@PathVariable UUID id, @Valid @RequestBody Link body) {
        if (!require(affiliationOf(id))) {
            throw ApiException.forbidden();
        }
        if (db.sql("update appointment set meeting_url = ? where id = ? and mode = 'VIDEO' and status in ('BOOKED','CHECKED_IN','IN_CONSULTATION')")
                .params(body.url(), id).update() == 0) {
            throw ApiException.conflict("NOT_VIDEO", "A link can only be added to an open video visit.", "Refresh the queue.");
        }
        appointments.event(id, CurrentUser.get().userId(), "MEETING_LINK_SET");
        appointments.tellPatient(id, "The video link will open 15 minutes before your visit");
    }

    @PostMapping("/appointments/{id}/on-the-way")
    @Transactional
    void onTheWay(@PathVariable UUID id) {
        require(affiliationOf(id));
        if (db.sql("update appointment set on_the_way_at = now() where id = ? and mode = 'HOME_VISIT' and status in ('BOOKED','CHECKED_IN') and on_the_way_at is null")
                .param(id).update() == 1) {
            appointments.event(id, CurrentUser.get().userId(), "ON_THE_WAY");
            appointments.tellPatient(id, "Your home visit is on the way");
        }
    }

    /** Records money the clinic received itself. It is a record, not a payment transaction. */
    @PostMapping("/appointments/{id}/payment-received")
    @Transactional
    void paymentReceived(@PathVariable UUID id, @Valid @RequestBody Received body) {
        require(affiliationOf(id));
        UUID me = CurrentUser.get().userId();
        UUID payment = UUID.randomUUID();
        db.sql("update payment set status = 'FAILED' where appointment_id = ? and status = 'PENDING'").param(id).update();
        int n = db.sql("""
                        insert into payment(id, appointment_id, amount_minor, method, status, recorded_by, paid_at, receipt_no)
                        select ?, a.id, a.fee_minor, ?, 'PAID', ?, now(), nextval('receipt_number') from appointment a
                        where a.id = ? and a.fee_minor > 0 and a.status <> 'CANCELLED' on conflict do nothing""")
                .params(payment, body.method(), me, id).update();
        if (n == 0) {
            throw ApiException.conflict("NOT_PAYABLE", "Already paid, cancelled, or no fee is listed.", "Refresh the queue.");
        }
        audit.success(me, "PAYMENT_RECORDED", "PAYMENT", payment, null, null);
    }

    @GetMapping("/affiliations/{id}/payments")
    List<Map<String, Object>> collections(@PathVariable UUID id,
                                          @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        require(id);
        return db.sql("""
                        select p.id, p.amount_minor "amountMinor", p.method, p.status, p.receipt_no "receiptNo",
                               coalesce(t.full_name, a.walk_in_name) "patient"
                        from payment p join appointment a on a.id = p.appointment_id left join patient t on t.id = a.patient_id
                        where a.affiliation_id = ? and p.status <> 'FAILED' and p.status <> 'PENDING'
                          and (p.status = 'REFUND_DUE' or (p.paid_at at time zone 'Asia/Kolkata')::date = ?)
                        order by p.paid_at""").params(id, date).query().listOfRows();
    }

    /** The clinic confirms it has returned the money. */
    @PostMapping("/payments/{id}/refunded")
    @Transactional
    void refunded(@PathVariable UUID id) {
        UUID affiliation = db.sql("select a.affiliation_id from payment p join appointment a on a.id = p.appointment_id where p.id = ?")
                .param(id).query(UUID.class).optional().orElseThrow(ApiException::forbidden);
        require(affiliation);
        if (db.sql("update payment set status = 'REFUNDED', refunded_at = now() where id = ? and status = 'REFUND_DUE'")
                .param(id).update() == 0) {
            throw ApiException.conflict("NOT_DUE", "No refund is waiting for this payment.", "Refresh.");
        }
        audit.success(CurrentUser.get().userId(), "PAYMENT_REFUNDED", "PAYMENT", id, null, null);
    }

    @GetMapping("/affiliations/{id}/waitlist")
    List<Map<String, Object>> waitlist(@PathVariable UUID id,
                                       @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        require(id);
        return db.sql("""
                        select w.id, p.full_name "patient", w.status, w.created_at "since" from waitlist w
                        join patient p on p.id = w.patient_id
                        where w.affiliation_id = ? and w.day = ? and w.status in ('WAITING','OFFERED') order by w.created_at""")
                .params(id, date).query().listOfRows();
    }

    @PostMapping("/affiliations/{id}/walk-ins")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void walkIn(@PathVariable UUID id, @Valid @RequestBody WalkIn body) {
        require(id);
        UUID me = CurrentUser.get().userId();
        LocalDate today = LocalDate.now(Slots.ZONE);
        Instant now = Instant.now();
        int token = db.sql("""
                        insert into queue_counter(affiliation_id, day, last_token) values (?,?,1)
                        on conflict (affiliation_id, day) do update set last_token = queue_counter.last_token + 1
                        returning last_token""").params(id, today).query(Integer.class).single();
        UUID appointment = UUID.randomUUID();
        int n = db.sql("""
                        insert into appointment(id, walk_in_name, affiliation_id, practitioner_id, facility_id, starts_at, ends_at,
                          walk_in, status, fee_minor, token, queue_date, booked_by, idempotency_key)
                        select ?, ?, a.id, a.practitioner_id, a.facility_id, ?, ?, true, 'CHECKED_IN', a.fee_minor, ?, ?, ?, ?
                        from affiliation a join listed_practitioner p on p.id = a.practitioner_id
                        join listed_facility f on f.id = a.facility_id where a.id = ?""")
                .params(appointment, body.name().trim(), Timestamp.from(now), Timestamp.from(now.plusSeconds(900)), token,
                        today, me, appointment.toString(), id).update();
        if (n == 0) {
            throw ApiException.conflict("NOT_LISTED", "This doctor or facility is not currently listed.", "Check verification status.");
        }
        appointments.event(appointment, me, "WALK_IN");
    }

    @PutMapping("/affiliations/{id}/delay")
    @Transactional
    void delay(@PathVariable UUID id, @Valid @RequestBody Delay body) {
        require(id);
        db.sql("""
                        insert into queue_counter(affiliation_id, day, last_token, delay_minutes) values (?,?,0,?)
                        on conflict (affiliation_id, day) do update set delay_minutes = excluded.delay_minutes""")
                .params(id, body.day(), body.minutes()).update();
        if (body.minutes() > 0) {
            db.sql("""
                            select id from appointment where affiliation_id = ? and status in ('BOOKED','CHECKED_IN')
                              and patient_id is not null and (starts_at at time zone 'Asia/Kolkata')::date = ?""")
                    .params(id, body.day()).query(UUID.class).list()
                    .forEach(a -> appointments.tellPatient(a, "Running about " + body.minutes() + " minutes late"));
        }
        audit.success(CurrentUser.get().userId(), "DELAY_SET", "AFFILIATION", id, null, null);
    }

    /** check-in, start, complete, no-show. Only the doctor starts or completes a consultation. */
    @PostMapping("/appointments/{id}/{action}")
    @Transactional
    void act(@PathVariable UUID id, @PathVariable String action) {
        UUID affiliation = affiliationOf(id);
        boolean doctor = require(affiliation);
        UUID me = CurrentUser.get().userId();
        String sql = switch (action) {
            case "check-in" -> """
                    with target as (select affiliation_id, (starts_at at time zone 'Asia/Kolkata')::date as day from appointment
                                    where id = :id and status = 'BOOKED'
                                      and (starts_at at time zone 'Asia/Kolkata')::date = (now() at time zone 'Asia/Kolkata')::date),
                    next as (insert into queue_counter(affiliation_id, day, last_token) select affiliation_id, day, 1 from target
                             on conflict (affiliation_id, day) do update set last_token = queue_counter.last_token + 1
                             returning last_token, day)
                    update appointment set status = 'CHECKED_IN', token = next.last_token, queue_date = next.day
                    from next where appointment.id = :id and appointment.status = 'BOOKED'""";
            case "start" -> "update appointment set status = 'IN_CONSULTATION' where id = :id and status = 'CHECKED_IN'";
            case "complete" -> "update appointment set status = 'COMPLETED' where id = :id and status = 'IN_CONSULTATION'";
            case "no-show" -> "update appointment set status = 'NO_SHOW' where id = :id and status = 'BOOKED' and starts_at < now()";
            default -> throw ApiException.notFound("Action");
        };
        if (!doctor && (action.equals("start") || action.equals("complete"))) {
            throw ApiException.forbidden();
        }
        if (db.sql(sql).param("id", id).update() == 0) {
            throw ApiException.conflict("NOT_ALLOWED_NOW", "That step does not apply to this appointment now.", "Refresh the queue.");
        }
        String event = action.toUpperCase().replace('-', '_');
        appointments.event(id, me, event);
        if (action.equals("no-show") && hasPatient(id)) {
            appointments.tellPatient(id, "Marked as missed. You can book again");
        }
    }

    @PostMapping("/appointments/{id}/cancellation")
    @Transactional
    void cancel(@PathVariable UUID id, @Valid @RequestBody Reason body) {
        require(affiliationOf(id));
        if (!appointments.cancel(id, CurrentUser.get().userId(), "PROVIDER", body.reason())) {
            throw ApiException.conflict("NOT_CANCELLABLE", "This appointment can no longer be cancelled.", "Refresh the queue.");
        }
    }

    private UUID affiliationOf(UUID appointmentId) {
        return db.sql("select affiliation_id from appointment where id = ?").param(appointmentId).query(UUID.class)
                .optional().orElseThrow(ApiException::forbidden);
    }

    private boolean hasPatient(UUID appointmentId) {
        return db.sql("select count(*) from appointment where id = ? and patient_id is not null").param(appointmentId)
                .query(Integer.class).single() == 1;
    }
}
