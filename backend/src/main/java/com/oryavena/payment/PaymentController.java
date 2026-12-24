package com.oryavena.payment;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.patient.PatientAccess;
import com.oryavena.patient.Scope;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;

import java.util.*;

@RestController
@RequestMapping("/api/v1")
public class PaymentController {
    record Outcome(boolean success) {
    }
    record Event(String eventId, String providerRef, String outcome, long amountMinor) {
    }

    private final JdbcClient db;
    private final PatientAccess access;
    private final Payments payments;
    private final AuditService audit;
    private final ObjectMapper json;

    public PaymentController(JdbcClient db, PatientAccess access, Payments payments, AuditService audit, ObjectMapper json) {
        this.db = db;
        this.access = access;
        this.payments = payments;
        this.audit = audit;
        this.json = json;
    }

    @GetMapping("/public/payments/options")
    Map<String, Object> options() {
        String provider = payments.gateway().map(PaymentGateway::name).orElse("");
        return Map.of("online", !provider.isEmpty(), "sandbox", provider.equals("sandbox"));
    }

    /** The amount comes from the appointment, never from the client. Asking again returns the same order. */
    @PostMapping("/patients/{patientId}/appointments/{appointmentId}/payment")
    @Transactional
    Map<String, Object> start(@PathVariable UUID patientId, @PathVariable UUID appointmentId) {
        var who = access.write(patientId, Scope.APPOINTMENTS);
        var gateway = payments.gateway().orElseThrow(() -> new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                "NO_PROVIDER", "Online payment is not available.", "Pay at the clinic."));
        Long fee = db.sql("""
                        select coalesce(fee_minor, 0) from appointment
                        where id = ? and patient_id = ? and status in ('BOOKED','CHECKED_IN') for update""")
                .params(appointmentId, patientId).query(Long.class).optional()
                .orElseThrow(() -> ApiException.conflict("NOT_PAYABLE", "This appointment cannot be paid online.", "Refresh the list."));
        if (fee <= 0) {
            throw ApiException.conflict("NO_FEE", "No fee is listed for this visit.", "Ask the clinic.");
        }
        var live = db.sql("select id, status, amount_minor \"amountMinor\" from payment where appointment_id = ? and status in ('PENDING','PAID','REFUND_DUE')")
                .param(appointmentId).query().listOfRows();
        if (!live.isEmpty()) {
            if (!"PENDING".equals(live.getFirst().get("status"))) {
                throw ApiException.conflict("ALREADY_PAID", "This visit is already paid.", "See your receipt.");
            }
            return live.getFirst();
        }
        UUID id = UUID.randomUUID();
        db.sql("""
                        insert into payment(id, appointment_id, amount_minor, method, provider, provider_ref, status, recorded_by)
                        values (?,?,?,'ONLINE',?,?,'PENDING',?)""")
                .params(id, appointmentId, fee, gateway.name(), gateway.createOrder(id, fee), who.userId()).update();
        audit.success(who.userId(), "PAYMENT_STARTED", "PAYMENT", id, who.subjectUserId(), null);
        return Map.of("id", id, "status", "PENDING", "amountMinor", fee);
    }

    /** Development only: stands in for the provider's payment page by sending its signed event. */
    @PostMapping("/patients/{patientId}/payments/{paymentId}/sandbox")
    void sandbox(@PathVariable UUID patientId, @PathVariable UUID paymentId, @RequestBody Outcome body) {
        access.write(patientId, Scope.APPOINTMENTS);
        if (payments.gateway().filter(g -> g.name().equals("sandbox")).isEmpty()) {
            throw ApiException.notFound("Sandbox");
        }
        var order = db.sql("""
                        select p.provider_ref, p.amount_minor from payment p join appointment a on a.id = p.appointment_id
                        where p.id = ? and a.patient_id = ? and p.provider = 'sandbox' and p.status = 'PENDING'""")
                .params(paymentId, patientId).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Payment"));
        String event = json.writeValueAsString(new Event(UUID.randomUUID().toString(), (String) order.get("provider_ref"),
                body.success() ? "PAID" : "FAILED", ((Number) order.get("amount_minor")).longValue()));
        webhook(event, payments.sign(event));
    }

    /** Public by design; the signature over the exact body is the authentication. */
    @PostMapping("/public/payments/webhook")
    void webhook(@RequestBody String body, @RequestHeader("X-Signature") String signature) {
        if (!payments.signatureValid(body, signature)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "BAD_SIGNATURE", "The signature is not valid.", "");
        }
        Event e = json.readValue(body, Event.class);
        payments.apply(e.eventId(), e.providerRef(), "PAID".equals(e.outcome()), e.amountMinor());
    }

    @GetMapping("/patients/{patientId}/payments")
    List<Map<String, Object>> receipts(@PathVariable UUID patientId) {
        access.read(patientId, Scope.APPOINTMENTS);
        return db.sql("""
                        select p.id, p.amount_minor "amountMinor", p.method, p.status, p.receipt_no "receiptNo", p.paid_at "paidAt",
                               p.provider, d.display_name "doctor", f.name "facility", a.starts_at "visitAt"
                        from payment p join appointment a on a.id = p.appointment_id
                        join practitioner d on d.id = a.practitioner_id join facility f on f.id = a.facility_id
                        where a.patient_id = ? and p.status in ('PAID','REFUND_DUE','REFUNDED') order by p.paid_at desc limit 100""")
                .param(patientId).query().listOfRows();
    }
}
