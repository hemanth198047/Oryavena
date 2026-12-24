package com.oryavena.emergency;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.patient.PatientAccess;
import com.oryavena.patient.Scope;
import com.oryavena.security.Crypto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/** Asking for help. No login, payment or location service is required to see contacts or to ask. */
@RestController
@RequestMapping("/api/v1")
public class RequestController {
    record Where(@DecimalMin("-90") @DecimalMax("90") Double lat, @DecimalMin("-180") @DecimalMax("180") Double lng,
                 @Size(max = 80) String city) {
    }
    record Ask(@NotBlank @Pattern(regexp = "\\+?[0-9 -]{8,16}") String phone, @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
               @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng, @Size(max = 300) String landmark,
               @NotNull @Pattern(regexp = "PATIENT_TRANSPORT|BASIC|ADVANCED|NEONATAL") String type, @Size(max = 500) String note,
               Boolean shareProfile) {
    }
    record Token(@NotBlank @Size(max = 200) String token) {
    }

    private final JdbcClient db;
    private final Dispatch dispatch;
    private final PatientAccess access;
    private final AuditService audit;

    public RequestController(JdbcClient db, Dispatch dispatch, PatientAccess access, AuditService audit) {
        this.db = db;
        this.dispatch = dispatch;
        this.access = access;
        this.audit = audit;
    }

    /** Listings that say they run an emergency department. It is their own statement, so people are told to call ahead. */
    @PostMapping("/public/emergency-nearby")
    List<Map<String, Object>> nearby(@Valid @RequestBody Where w) {
        boolean located = w.lat() != null && w.lng() != null;
        String distance = located ? Dispatch.km("f.lat", "f.lng", ":lat", ":lng") : "null::float8";
        var q = db.sql("""
                select f.id, f.name, f.address, f.city, f.phone, f.lat, f.lng, f.emergency_confirmed_at "confirmedAt", %s "km"
                from listed_facility f where f.has_emergency and (cast(:city as text) is null or lower(f.city) = lower(:city))
                order by %s limit 15""".formatted(distance, located ? "\"km\"" : "f.name"))
                .param("city", w.city() == null || w.city().isBlank() ? null : w.city().trim());
        if (located) {
            q = q.param("lat", w.lat()).param("lng", w.lng());
        }
        return q.query().listOfRows();
    }

    @PostMapping("/public/ambulance/requests")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, Object> ask(@Valid @RequestBody Ask a) {
        return create(a, null, null);
    }

    @PostMapping("/patients/{patientId}/ambulance-requests")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, Object> askFor(@PathVariable UUID patientId, @Valid @RequestBody Ask a) {
        var who = access.write(patientId, Scope.EMERGENCY);
        var out = create(a, patientId, who.userId());
        audit.success(who.userId(), "AMBULANCE_REQUESTED", "PATIENT", patientId, who.subjectUserId(), null);
        return out;
    }

    private Map<String, Object> create(Ask a, UUID patientId, UUID userId) {
        String token = Crypto.randomToken(), phone = a.phone().replaceAll("[ -]", "");
        UUID id = UUID.randomUUID();
        // Repeat requests are never refused: blocking a real emergency is worse than a duplicate, which dispatchers see flagged.
        db.sql("""
                        insert into ambulance_request(id, token_hash, patient_id, created_by, phone, phone_hash, lat, lng, landmark, note,
                          type_needed, share_profile) values (?,?,?,?,?,?,?,?,?,?,?,?)""")
                .params(id, Crypto.sha256(token), patientId, userId, dispatch.seal(phone), Crypto.sha256(phone), a.lat(), a.lng(),
                        dispatch.seal(a.landmark()), dispatch.seal(a.note()), a.type(),
                        patientId != null && Boolean.TRUE.equals(a.shareProfile())).update();
        dispatch.event(id, userId, "REQUESTED", null);
        dispatch.offer(id);
        return Map.of("token", token, "status", status(id).get("status"));
    }

    private Map<String, Object> status(UUID id) {
        return db.sql("""
                        select r.status, r.created_at "createdAt", r.eta_minutes "etaMinutes", r.charge_minor "chargeMinor",
                               o.name "operator", v.registration, v.type, v.phone "vehiclePhone", f.name "destination",
                               case when r.status in ('ACCEPTED','EN_ROUTE') and v.lat is not null then %s end "kmAway",
                               case when r.status in ('ACCEPTED','EN_ROUTE') then v.location_at end "locationAt"
                        from ambulance_request r left join organization o on o.id = r.org_id
                        left join ambulance_vehicle v on v.id = r.vehicle_id left join facility f on f.id = r.destination_id
                        where r.id = ?""".formatted(Dispatch.km("v.lat", "v.lng", "r.lat", "r.lng"))).param(id).query().singleRow();
    }

    private UUID byToken(String token) {
        return db.sql("select id from ambulance_request where token_hash = ?").param(Crypto.sha256(token)).query(UUID.class)
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "UNKNOWN_REQUEST", "Request not found.",
                        "Call 108 or 112."));
    }

    @PostMapping("/public/ambulance/status")
    ResponseEntity<Map<String, Object>> track(@Valid @RequestBody Token t) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(status(byToken(t.token())));
    }

    @PostMapping("/public/ambulance/cancel")
    @Transactional
    void cancel(@Valid @RequestBody Token t) {
        UUID id = byToken(t.token());
        var was = db.sql("select org_id, vehicle_id from ambulance_request where id = ? and status in ('REQUESTED','ACCEPTED','EN_ROUTE','ARRIVED') for update")
                .param(id).query().listOfRows();
        if (was.isEmpty()) {
            throw ApiException.conflict("NOT_CANCELLABLE", "This request can no longer be cancelled here.", "Speak to the crew.");
        }
        db.sql("update ambulance_request set status = 'CANCELLED' where id = ?").param(id).update();
        db.sql("update dispatch_offer set status = 'EXPIRED' where request_id = ? and status = 'OFFERED'").param(id).update();
        dispatch.event(id, null, "CANCELLED", null);
        if (was.getFirst().get("vehicle_id") != null) {
            db.sql("update ambulance_vehicle set available = true where id = ?").param(was.getFirst().get("vehicle_id")).update();
            dispatch.tellStaff((UUID) was.getFirst().get("org_id"), List.of("AMBULANCE_DISPATCHER", "AMBULANCE_CREW"),
                    "An ambulance request was cancelled", "/dispatch");
        }
    }
}
