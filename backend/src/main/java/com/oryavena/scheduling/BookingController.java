package com.oryavena.scheduling;

import com.oryavena.common.ApiException;
import com.oryavena.patient.PatientAccess;
import com.oryavena.patient.Scope;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/** The patient side: find a time, book, move, cancel, arrive, wait and review. Payment is at the clinic. */
@RestController
@RequestMapping("/api/v1")
public class BookingController {
    record Book(@NotNull UUID affiliationId, @NotNull Instant startsAt, @Size(max = 300) String reason,
                @NotBlank @Size(max = 60) String idempotencyKey) {
    }
    record Move(@NotNull Instant startsAt, @NotBlank @Size(max = 60) String idempotencyKey) {
    }
    record Cancel(@Size(max = 300) String reason) {
    }
    record Wait(@NotNull UUID affiliationId, @NotNull @FutureOrPresent LocalDate day) {
    }
    record Review(@Min(1) @Max(5) int rating, @Size(max = 1000) String comment) {
    }

    private final JdbcClient db;
    private final PatientAccess access;
    private final Slots slots;
    private final Appointments appointments;

    public BookingController(JdbcClient db, PatientAccess access, Slots slots, Appointments appointments) {
        this.db = db;
        this.access = access;
        this.slots = slots;
        this.appointments = appointments;
    }

    /** Public: a doctor's bookable places and open times. */
    @GetMapping("/public/doctors/{doctorId}/booking-places")
    List<Map<String, Object>> places(@PathVariable UUID doctorId) {
        return db.sql("""
                        select a.id "affiliationId", f.name, f.city, a.fee_minor "feeMinor"
                        from affiliation a join listed_facility f on f.id = a.facility_id
                        join listed_practitioner p on p.id = a.practitioner_id
                        where p.id = ? and a.status = 'ACTIVE' and 'IN_PERSON' = any(a.modes) order by f.name""")
                .param(doctorId).query().listOfRows();
    }

    @GetMapping("/public/affiliations/{affiliationId}/slots")
    List<Slots.Slot> slots(@PathVariable UUID affiliationId,
                           @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return slots.open(affiliationId, date);
    }

    @GetMapping("/patients/{patientId}/appointments")
    List<Map<String, Object>> list(@PathVariable UUID patientId) {
        access.read(patientId, Scope.APPOINTMENTS);
        return db.sql("""
                        select a.id, a.affiliation_id "affiliationId", p.id "doctorId", p.display_name "doctor",
                               f.name "facility", f.phone, a.starts_at "startsAt", a.status, a.reason, a.fee_minor "feeMinor",
                               a.token, a.cancel_reason "cancelReason", a.cancelled_by "cancelledBy", q.delay_minutes "delayMinutes",
                               case when a.status = 'CHECKED_IN' then
                                 (select count(*) from appointment b where b.affiliation_id = a.affiliation_id
                                    and b.queue_date = a.queue_date and b.status in ('CHECKED_IN','IN_CONSULTATION')
                                    and b.token < a.token) end "ahead",
                               r.id is not null "reviewed"
                        from appointment a join practitioner p on p.id = a.practitioner_id
                        join facility f on f.id = a.facility_id
                        left join queue_counter q on q.affiliation_id = a.affiliation_id
                          and q.day = (a.starts_at at time zone 'Asia/Kolkata')::date
                        left join review r on r.appointment_id = a.id
                        where a.patient_id = ? order by a.starts_at desc limit 100""")
                .param(patientId).query().listOfRows();
    }

    @PostMapping("/patients/{patientId}/appointments")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, UUID> book(@PathVariable UUID patientId, @Valid @RequestBody Book body) {
        var who = access.write(patientId, Scope.APPOINTMENTS);
        var repeat = db.sql("select id from appointment where booked_by = ? and idempotency_key = ? and patient_id = ?")
                .params(who.userId(), body.idempotencyKey(), patientId).query(UUID.class).optional();
        if (repeat.isPresent()) {
            return Map.of("id", repeat.get());
        }
        return Map.of("id", create(patientId, body.affiliationId(), body.startsAt(), body.reason(),
                body.idempotencyKey(), who.userId(), null));
    }

    private UUID create(UUID patientId, UUID affiliationId, Instant startsAt, String reason, String key, UUID me, UUID from) {
        Slots.Slot slot = slots.open(affiliationId, startsAt.atZone(Slots.ZONE).toLocalDate()).stream()
                .filter(s -> s.startsAt().equals(startsAt)).findFirst().orElseThrow(BookingController::taken);
        UUID id = UUID.randomUUID();
        try {
            db.sql("""
                            insert into appointment(id, patient_id, affiliation_id, practitioner_id, facility_id, starts_at,
                              ends_at, status, reason, fee_minor, booked_by, idempotency_key, rescheduled_from)
                            select ?, ?, a.id, a.practitioner_id, a.facility_id, ?, ?, 'BOOKED', ?, a.fee_minor, ?, ?, ?
                            from affiliation a where a.id = ?""")
                    .params(id, patientId, Timestamp.from(slot.startsAt()), Timestamp.from(slot.endsAt()), reason, me, key,
                            from, affiliationId)
                    .update();
        } catch (DataIntegrityViolationException e) {
            throw taken();
        }
        appointments.event(id, me, "BOOKED");
        appointments.tellPatient(id, "Appointment booked");
        db.sql("update waitlist set status = 'CLOSED' where patient_id = ? and affiliation_id = ? and day = ? and status <> 'CLOSED'")
                .params(patientId, affiliationId, startsAt.atZone(Slots.ZONE).toLocalDate()).update();
        return id;
    }

    /** One transaction: if the new time is gone, the old appointment stays. */
    @PostMapping("/patients/{patientId}/appointments/{id}/reschedule")
    @Transactional
    Map<String, UUID> reschedule(@PathVariable UUID patientId, @PathVariable UUID id, @Valid @RequestBody Move body) {
        var who = access.write(patientId, Scope.APPOINTMENTS);
        var old = db.sql("select affiliation_id, reason from appointment where id = ? and patient_id = ? and status = 'BOOKED' and starts_at > now()")
                .params(id, patientId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> ApiException.conflict("NOT_MOVABLE", "Only an upcoming booking can be moved.", "Refresh the list."));
        appointments.cancel(id, who.userId(), "PATIENT", "Rescheduled");
        return Map.of("id", create(patientId, (UUID) old.get("affiliation_id"), body.startsAt(), (String) old.get("reason"),
                body.idempotencyKey(), who.userId(), id));
    }

    @PostMapping("/patients/{patientId}/appointments/{id}/cancel")
    @Transactional
    void cancel(@PathVariable UUID patientId, @PathVariable UUID id, @Valid @RequestBody Cancel body) {
        var who = access.write(patientId, Scope.APPOINTMENTS);
        requireOwn(patientId, id);
        if (!appointments.cancel(id, who.userId(), "PATIENT", body.reason())) {
            throw ApiException.conflict("NOT_CANCELLABLE", "This appointment can no longer be cancelled.", "Contact the clinic.");
        }
    }

    /** "I have arrived": from two hours before the time until it ends. */
    @PostMapping("/patients/{patientId}/appointments/{id}/check-in")
    @Transactional
    void checkIn(@PathVariable UUID patientId, @PathVariable UUID id) {
        var who = access.write(patientId, Scope.APPOINTMENTS);
        requireOwn(patientId, id);
        int n = db.sql("""
                        with target as (select affiliation_id, (starts_at at time zone 'Asia/Kolkata')::date as day from appointment
                                        where id = :id and status = 'BOOKED' and now() between starts_at - interval '2 hours' and ends_at),
                        next as (insert into queue_counter(affiliation_id, day, last_token) select affiliation_id, day, 1 from target
                                 on conflict (affiliation_id, day) do update set last_token = queue_counter.last_token + 1
                                 returning last_token, day)
                        update appointment set status = 'CHECKED_IN', token = next.last_token, queue_date = next.day
                        from next where appointment.id = :id and appointment.status = 'BOOKED'""")
                .param("id", id).update();
        if (n == 0) {
            throw ApiException.conflict("CHECK_IN_CLOSED", "Check-in opens two hours before your time.", "Ask at the front desk.");
        }
        appointments.event(id, who.userId(), "CHECKED_IN");
    }

    @PostMapping("/patients/{patientId}/waitlist")
    @ResponseStatus(HttpStatus.CREATED)
    void waitlist(@PathVariable UUID patientId, @Valid @RequestBody Wait body) {
        var who = access.write(patientId, Scope.APPOINTMENTS);
        int n = db.sql("""
                        insert into waitlist(id, patient_id, affiliation_id, day, created_by)
                        select ?, ?, a.id, ?, ? from affiliation a join listed_practitioner p on p.id = a.practitioner_id
                        where a.id = ? and a.status = 'ACTIVE' on conflict do nothing""")
                .params(UUID.randomUUID(), patientId, body.day(), who.userId(), body.affiliationId()).update();
        if (n == 0) {
            throw ApiException.conflict("ALREADY_WAITING", "You are already waiting for that day.", "We will notify you.");
        }
    }

    /** Only the patient or a guardian, only after a completed visit, once, and published after moderation. */
    @PostMapping("/patients/{patientId}/appointments/{id}/review")
    @ResponseStatus(HttpStatus.ACCEPTED)
    void review(@PathVariable UUID patientId, @PathVariable UUID id, @Valid @RequestBody Review body) {
        var who = access.manage(patientId);
        int n = db.sql("""
                        insert into review(id, appointment_id, practitioner_id, author_user_id, rating, comment)
                        select ?, a.id, a.practitioner_id, ?, ?, ? from appointment a join practitioner p on p.id = a.practitioner_id
                        where a.id = ? and a.patient_id = ? and a.status = 'COMPLETED' and p.user_id <> ?
                          and a.starts_at > now() - interval '90 days'
                        on conflict do nothing""")
                .params(UUID.randomUUID(), who.userId(), body.rating(),
                        body.comment() == null || body.comment().isBlank() ? null : body.comment().trim(), id, patientId, who.userId())
                .update();
        if (n == 0) {
            throw ApiException.conflict("REVIEW_NOT_ALLOWED", "Each completed visit can be reviewed once, within 90 days.",
                    "Check your appointment list.");
        }
    }

    private void requireOwn(UUID patientId, UUID id) {
        if (db.sql("select count(*) from appointment where id = ? and patient_id = ?").params(id, patientId)
                .query(Integer.class).single() == 0) {
            throw ApiException.notFound("Appointment");
        }
    }

    private static ApiException taken() {
        return ApiException.conflict("SLOT_TAKEN", "That time is no longer available, or clashes with another appointment.",
                "Choose another time or join the waiting list.");
    }
}
