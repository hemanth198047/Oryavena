package com.oryavena.platform;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.identity.SessionService;
import com.oryavena.scheduling.Appointments;
import com.oryavena.security.CurrentUser;
import com.oryavena.tenancy.AccessPolicy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Platform administration. No endpoint here reads patient records. */
@RestController
@RequestMapping("/api/v1/platform")
public class PlatformController {
    record TenantStatus(@NotNull @Pattern(regexp = "ACTIVE|SUSPENDED|CLOSED") String status,
                        @NotBlank @Size(max = 300) String reason) {
    }
    record UserStatus(@NotNull @Pattern(regexp = "ACTIVE|SUSPENDED") String status) {
    }
    record Flag(boolean enabled, @Size(max = 200) String description) {
    }

    private final JdbcClient db;
    private final AccessPolicy access;
    private final AuditService audit;
    private final SessionService sessions;

    private final Appointments appointments;

    public PlatformController(JdbcClient db, AccessPolicy access, AuditService audit, SessionService sessions,
                              Appointments appointments) {
        this.appointments = appointments;
        this.db = db;
        this.access = access;
        this.audit = audit;
        this.sessions = sessions;
    }

    @GetMapping("/organizations")
    List<Map<String, Object>> organizations() {
        access.requirePlatformAdmin();
        return db.sql("""
                        select id, name, type, status, status_reason "statusReason", created_at "createdAt"
                        from organization order by (status = 'PENDING') desc, created_at desc limit 200""")
                .query().listOfRows();
    }

    @PutMapping("/organizations/{id}/status")
    @Transactional
    void organizationStatus(@PathVariable UUID id, @Valid @RequestBody TenantStatus body) {
        UUID me = access.requirePlatformAdmin().userId();
        int n = db.sql("update organization set status = ?, status_reason = ? where id = ? and status <> 'CLOSED'")
                .params(body.status(), body.reason(), id).update();
        if (n == 0) {
            throw ApiException.notFound("Open organization");
        }
        if (!body.status().equals("ACTIVE")) {
            appointments.cancelUpcoming("f.org_id = ?", id, me, "The facility is unavailable");
        }
        audit.success(me, "ORGANIZATION_" + body.status(), "ORGANIZATION", id, null, id);
    }

    @GetMapping("/users")
    List<Map<String, Object>> users(@RequestParam(defaultValue = "") String q) {
        access.requirePlatformAdmin();
        String like = "%" + q.trim().replace("%", "").replace("_", "") + "%";
        return db.sql("""
                        select id, display_name "displayName", email, phone, status, platform_admin "platformAdmin"
                        from app_user where display_name ilike ? or email ilike ? or phone like ?
                        order by created_at desc limit 50""").params(like, like, like).query().listOfRows();
    }

    @PutMapping("/users/{id}/status")
    @Transactional
    void userStatus(@PathVariable UUID id, @Valid @RequestBody UserStatus body) {
        CurrentUser me = access.requirePlatformAdmin();
        if (me.userId().equals(id)) {
            throw ApiException.badRequest("SELF", "You cannot change your own status.");
        }
        int n = db.sql("update app_user set status = ? where id = ? and password_hash is not null")
                .params(body.status(), id).update();
        if (n == 0) {
            throw ApiException.notFound("Verified user");
        }
        if (body.status().equals("SUSPENDED")) {
            sessions.revokeAll(id, null, "SUSPENDED");
            appointments.cancelUpcoming("a.practitioner_id in (select id from practitioner where user_id = ?)", id,
                    me.userId(), "The provider is unavailable");
        }
        audit.success(me.userId(), "USER_" + body.status(), "USER", id, id, null);
    }

    @GetMapping("/feature-flags")
    List<Map<String, Object>> flags() {
        access.requirePlatformAdmin();
        return db.sql("select key, enabled, description, updated_at \"updatedAt\" from feature_flag order by key")
                .query().listOfRows();
    }

    @PutMapping("/feature-flags/{key}")
    @Transactional
    void setFlag(@PathVariable String key, @Valid @RequestBody Flag body) {
        UUID me = access.requirePlatformAdmin().userId();
        if (!key.matches("[a-z0-9.-]{2,60}")) {
            throw ApiException.badRequest("FLAG_KEY", "Use lower-case letters, digits, dots and dashes.");
        }
        db.sql("""
                        insert into feature_flag(key, enabled, description, updated_by) values (?,?,?,?)
                        on conflict (key) do update set enabled = excluded.enabled,
                          description = coalesce(excluded.description, feature_flag.description),
                          updated_by = excluded.updated_by, updated_at = now()""")
                .params(key, body.enabled(), body.description(), me).update();
        audit.success(me, body.enabled() ? "FLAG_ENABLED" : "FLAG_DISABLED", "FEATURE_FLAG", key, null, null);
    }
}
