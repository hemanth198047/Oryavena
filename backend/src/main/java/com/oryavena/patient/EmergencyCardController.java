package com.oryavena.patient;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.security.Crypto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/** A time-limited link the patient chooses to create for responders. Confidential items are never included. */
@RestController
@RequestMapping("/api/v1")
public class EmergencyCardController {
    record NewCard(@Min(1) @Max(720) int hours) {
    }
    record Open(@NotBlank String token) {
    }

    private final JdbcClient db;
    private final PatientAccess access;
    private final AuditService audit;

    public EmergencyCardController(JdbcClient db, PatientAccess access, AuditService audit) {
        this.db = db;
        this.access = access;
        this.audit = audit;
    }

    @GetMapping("/patients/{patientId}/emergency-cards")
    List<Map<String, Object>> list(@PathVariable UUID patientId) {
        access.manage(patientId);
        return db.sql("""
                        select id, created_at "createdAt", expires_at "expiresAt" from emergency_card
                        where patient_id = ? and revoked_at is null and expires_at > now() order by created_at desc""")
                .param(patientId).query().listOfRows();
    }

    @PostMapping("/patients/{patientId}/emergency-cards")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, String> create(@PathVariable UUID patientId, @Valid @RequestBody NewCard body) {
        var a = access.manage(patientId);
        String token = Crypto.randomToken();
        UUID id = UUID.randomUUID();
        db.sql("""
                        insert into emergency_card(id, patient_id, token_hash, created_by, expires_at)
                        values (?,?,?,?, now() + make_interval(hours => ?))""")
                .params(id, patientId, Crypto.sha256(token), a.userId(), body.hours()).update();
        audit.success(a.userId(), "EMERGENCY_CARD_CREATED", "EMERGENCY_CARD", id, a.subjectUserId(), null);
        return Map.of("token", token);
    }

    @DeleteMapping("/patients/{patientId}/emergency-cards/{id}")
    @Transactional
    void revoke(@PathVariable UUID patientId, @PathVariable UUID id) {
        var a = access.manage(patientId);
        if (db.sql("update emergency_card set revoked_at = now() where id = ? and patient_id = ? and revoked_at is null")
                .params(id, patientId).update() == 1) {
            audit.success(a.userId(), "EMERGENCY_CARD_REVOKED", "EMERGENCY_CARD", id, a.subjectUserId(), null);
        }
    }

    private record Card(UUID id, UUID patientId, UUID subject) {
    }

    /** POST keeps the token out of URLs and server access logs. */
    @PostMapping("/public/emergency-card")
    ResponseEntity<Map<String, Object>> open(@Valid @RequestBody Open body) {
        Card card = db.sql("""
                        select c.id, c.patient_id, coalesce(p.owner_user_id, p.created_by)
                        from emergency_card c join patient p on p.id = c.patient_id
                        where c.token_hash = ? and c.revoked_at is null and c.expires_at > now()""")
                .param(Crypto.sha256(body.token()))
                .query((rs, i) -> new Card(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class)))
                .optional().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "CARD_UNAVAILABLE",
                        "This card has expired or was withdrawn.", "Call 112 for emergency help."));
        Map<String, Object> out = new LinkedHashMap<>(db.sql("""
                        select full_name "fullName", date_of_birth "dateOfBirth", blood_group "bloodGroup"
                        from patient where id = ?""").param(card.patientId()).query().singleRow());
        out.put("entries", db.sql("""
                        select e.type, v.title, v.severity, v.details
                        from health_entry e join health_entry_version v on v.entry_id = e.id and v.version = e.current_version
                        where e.patient_id = ? and not e.confidential and v.status = 'ACTIVE'
                          and e.type in ('ALLERGY','ADVERSE_REACTION','CONDITION','MEDICATION')
                        order by e.type""").param(card.patientId()).query().listOfRows());
        out.put("contacts", db.sql("select name, relation, phone from emergency_contact where patient_id = ? order by priority")
                .param(card.patientId()).query().listOfRows());
        out.put("source", "Reported by the patient or family. Not clinically verified.");
        audit.success(null, "EMERGENCY_CARD_OPENED", "EMERGENCY_CARD", card.id(), card.subject(), null);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(out);
    }
}
