package com.oryavena.identity;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.security.Crypto;
import com.oryavena.security.CurrentUser;
import com.oryavena.security.Totp;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/me")
public class AccountController {
    record Preferences(@NotBlank @Size(max = 120) String displayName,
                       @NotNull @Pattern(regexp = "en|hi|kn|te|ta") String preferredLanguage,
                       boolean largeText, boolean highContrast, boolean elderlyMode) {
    }
    record ChangePassword(@NotBlank String currentPassword, @NotNull @Size(min = 12, max = 72) String newPassword) {
    }
    record Code(@NotBlank String code) {
    }
    record Password(@NotBlank String password) {
    }

    private final JdbcClient db;
    private final PasswordEncoder passwords;
    private final SessionService sessions;
    private final AuditService audit;
    private final Crypto crypto;

    public AccountController(JdbcClient db, PasswordEncoder passwords, SessionService sessions, AuditService audit,
                             Crypto crypto) {
        this.db = db;
        this.passwords = passwords;
        this.sessions = sessions;
        this.audit = audit;
        this.crypto = crypto;
    }

    @GetMapping
    Map<String, Object> me() {
        CurrentUser u = CurrentUser.get();
        Map<String, Object> out = new java.util.HashMap<>(db.sql("""
                        select id, email, phone, display_name "displayName", preferred_language "preferredLanguage",
                               large_text "largeText", high_contrast "highContrast", elderly_mode "elderlyMode",
                               mfa_enabled "mfaEnabled", platform_admin "platformAdmin"
                        from app_user where id = ?""").param(u.userId()).query().singleRow());
        out.put("mfaSession", u.mfa());
        return out;
    }

    @PutMapping("/preferences")
    void preferences(@Valid @RequestBody Preferences p) {
        db.sql("""
                        update app_user set display_name = ?, preferred_language = ?, large_text = ?, high_contrast = ?,
                               elderly_mode = ? where id = ?""")
                .params(p.displayName().trim(), p.preferredLanguage(), p.largeText(), p.highContrast(), p.elderlyMode(),
                        CurrentUser.get().userId()).update();
    }

    @PostMapping("/password")
    void changePassword(@Valid @RequestBody ChangePassword body) {
        CurrentUser u = CurrentUser.get();
        requirePassword(u.userId(), body.currentPassword());
        db.sql("update app_user set password_hash = ? where id = ?")
                .params(passwords.encode(body.newPassword()), u.userId()).update();
        sessions.revokeAll(u.userId(), u.sessionId(), "PASSWORD_CHANGED");
        audit.success(u.userId(), "PASSWORD_CHANGED", "USER", u.userId(), u.userId(), null);
    }

    @GetMapping("/sessions")
    List<Map<String, Object>> list() {
        CurrentUser u = CurrentUser.get();
        return db.sql("""
                        select id, user_agent "userAgent", created_at "createdAt", last_used_at "lastUsedAt",
                               id = ? "current"
                        from user_session where user_id = ? and revoked_at is null and expires_at > now()
                        order by last_used_at desc""").params(u.sessionId(), u.userId()).query().listOfRows();
    }

    @DeleteMapping("/sessions/{id}")
    void revoke(@PathVariable UUID id) {
        UUID me = CurrentUser.get().userId();
        sessions.revoke(me, id, "USER_REVOKED");
        audit.success(me, "SESSION_REVOKED", "SESSION", id, me, null);
    }

    /** Starts enrolment. MFA is not active until a code from the new secret is confirmed. */
    @PostMapping("/mfa/setup")
    Map<String, String> setupMfa(@Valid @RequestBody Password body) {
        UUID me = CurrentUser.get().userId();
        requirePassword(me, body.password());
        byte[] secret = Crypto.randomBytes(20);
        int n = db.sql("update app_user set mfa_secret = ? where id = ? and not mfa_enabled")
                .params(crypto.encrypt(secret), me).update();
        if (n == 0) {
            throw ApiException.conflict("MFA_ALREADY_ON", "Two-step sign-in is already on.", "Turn it off first to replace it.");
        }
        String base32 = Totp.base32(secret);
        return Map.of("secret", base32, "otpauthUri", "otpauth://totp/Oryavena?secret=" + base32 + "&issuer=Oryavena");
    }

    @PostMapping("/mfa/confirm")
    void confirmMfa(@Valid @RequestBody Code body) {
        CurrentUser u = CurrentUser.get();
        byte[] secret = db.sql("select mfa_secret from app_user where id = ?").param(u.userId())
                .query((rs, i) -> rs.getBytes(1)).single();
        long step = secret == null ? -1 : Totp.matchingStep(crypto.decrypt(secret), body.code().trim());
        if (step < 0) {
            throw ApiException.badRequest("MFA_CODE_INVALID", "That code does not match. Check your phone's time.");
        }
        db.sql("update app_user set mfa_enabled = true, mfa_last_step = ? where id = ?").params(step, u.userId()).update();
        db.sql("update user_session set mfa_passed = true where id = ?").param(u.sessionId()).update();
        sessions.revokeAll(u.userId(), u.sessionId(), "MFA_ENABLED");
        audit.success(u.userId(), "MFA_ENABLED", "USER", u.userId(), u.userId(), null);
    }

    @PostMapping("/mfa/disable")
    void disableMfa(@Valid @RequestBody Password body) {
        CurrentUser u = CurrentUser.get();
        requirePassword(u.userId(), body.password());
        if (!u.mfa()) {
            throw ApiException.forbidden();
        }
        db.sql("update app_user set mfa_enabled = false, mfa_secret = null, mfa_last_step = null where id = ?")
                .param(u.userId()).update();
        db.sql("update user_session set mfa_passed = false where user_id = ?").param(u.userId()).update();
        audit.success(u.userId(), "MFA_DISABLED", "USER", u.userId(), u.userId(), null);
    }

    private void requirePassword(UUID userId, String password) {
        String hash = db.sql("select password_hash from app_user where id = ?").param(userId).query(String.class).single();
        if (!passwords.matches(password, hash)) {
            throw ApiException.badRequest("PASSWORD_WRONG", "Your current password is not correct.");
        }
    }
}
