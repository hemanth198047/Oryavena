package com.oryavena.patient;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.identity.Contacts;
import com.oryavena.security.Crypto;
import com.oryavena.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

/** Caregiver delegation: explicit scopes, a purpose, an expiry, and revocation at any time. */
@RestController
@RequestMapping("/api/v1")
public class SharingController {
    record Share(@NotBlank String contact, @NotEmpty Set<Scope> scopes, boolean canWrite,
                 @NotBlank @Size(max = 300) String purpose, @Min(1) @Max(365) int days) {
    }
    record Accept(@NotBlank String token) {
    }

    private final JdbcClient db;
    private final PatientAccess access;
    private final AuditService audit;

    public SharingController(JdbcClient db, PatientAccess access, AuditService audit) {
        this.db = db;
        this.access = access;
        this.audit = audit;
    }

    @GetMapping("/patients/{patientId}/delegations")
    List<Map<String, Object>> list(@PathVariable UUID patientId) {
        access.manage(patientId);
        return db.sql("""
                        select d.id, d.grantee_contact "contact", u.display_name "name", array_to_string(d.scopes, ',') scopes,
                               d.can_write "canWrite", d.purpose, d.expires_at "expiresAt",
                               case when d.revoked_at is not null then 'REVOKED'
                                    when d.expires_at <= now() then 'EXPIRED'
                                    when d.accepted_at is not null then 'ACTIVE'
                                    when d.invite_expires_at <= now() then 'EXPIRED'
                                    else 'INVITED' end status
                        from delegation d left join app_user u on u.id = d.grantee_user_id
                        where d.patient_id = ? order by d.created_at desc""")
                .param(patientId).query().listOfRows();
    }

    @PostMapping("/patients/{patientId}/delegations")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, String> share(@PathVariable UUID patientId, @Valid @RequestBody Share body) {
        var a = access.manage(patientId);
        String token = Crypto.randomToken();
        UUID id = UUID.randomUUID();
        String scopes = body.scopes().stream().map(Enum::name).sorted().collect(Collectors.joining(","));
        db.sql("""
                        insert into delegation(id, patient_id, grantor_user_id, grantee_contact, scopes, can_write, purpose,
                                               token_hash, invite_expires_at, expires_at)
                        values (?,?,?,?, string_to_array(?, ','), ?,?,?, now() + interval '7 days', now() + make_interval(days => ?))""")
                .params(id, patientId, a.userId(), Contacts.normalize(body.contact()), scopes, body.canWrite(),
                        body.purpose().trim(), Crypto.sha256(token), body.days()).update();
        audit.success(a.userId(), "ACCESS_SHARED", "DELEGATION", id, a.subjectUserId(), null);
        return Map.of("token", token);
    }

    private record Accepted(UUID id, UUID grantor) {
    }

    @PostMapping("/delegations/accept")
    @Transactional
    void accept(@Valid @RequestBody Accept body) {
        UUID me = CurrentUser.get().userId();
        Accepted a = db.sql("""
                        update delegation d set accepted_at = now(), grantee_user_id = u.id from app_user u
                        where d.token_hash = ? and u.id = ? and (d.grantee_contact = u.email or d.grantee_contact = u.phone)
                          and d.accepted_at is null and d.revoked_at is null and d.invite_expires_at > now()
                          and d.expires_at > now() and d.grantor_user_id <> u.id
                        returning d.id, d.grantor_user_id""")
                .params(Crypto.sha256(body.token().trim()), me)
                .query((rs, i) -> new Accepted(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)))
                .optional().orElseThrow(() -> ApiException.badRequest("INVITE_INVALID",
                        "This invitation is not valid for your account. Ask for a new one."));
        audit.success(me, "ACCESS_ACCEPTED", "DELEGATION", a.id(), a.grantor(), null);
    }

    @PostMapping("/patients/{patientId}/delegations/{id}/revoke")
    @Transactional
    void revoke(@PathVariable UUID patientId, @PathVariable UUID id) {
        var a = access.manage(patientId);
        if (db.sql("update delegation set revoked_at = now() where id = ? and patient_id = ? and revoked_at is null")
                .params(id, patientId).update() == 1) {
            audit.success(a.userId(), "ACCESS_REVOKED", "DELEGATION", id, a.subjectUserId(), null);
        }
    }
}
