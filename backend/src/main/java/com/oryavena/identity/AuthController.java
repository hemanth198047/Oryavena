package com.oryavena.identity;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.common.AppProperties;
import com.oryavena.security.Crypto;
import com.oryavena.security.Totp;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    record Register(@NotBlank String contact, @NotNull @Size(min = 12, max = 72) String password,
                    @NotBlank @Size(max = 120) String displayName) {
    }
    record Verify(@NotNull UUID challengeId, @NotBlank String code) {
    }
    record Login(@NotBlank String contact, @NotBlank String password, String totp) {
    }
    record Forgot(@NotBlank String contact) {
    }
    record Reset(@NotNull UUID challengeId, @NotBlank String code, @NotNull @Size(min = 12, max = 72) String password) {
    }
    record Challenge(UUID challengeId) {
    }

    private static final String COOKIE = "oryavena_refresh";

    private final JdbcClient db;
    private final PasswordEncoder passwords;
    private final OtpService otp;
    private final SessionService sessions;
    private final AuditService audit;
    private final AppProperties props;
    private final Crypto crypto;
    private final String dummyHash;

    public AuthController(JdbcClient db, PasswordEncoder passwords, OtpService otp, SessionService sessions,
                          AuditService audit, AppProperties props, Crypto crypto) {
        this.db = db;
        this.passwords = passwords;
        this.otp = otp;
        this.sessions = sessions;
        this.audit = audit;
        this.props = props;
        this.crypto = crypto;
        this.dummyHash = passwords.encode(Crypto.randomToken());
    }

    /** The password is held on the challenge and applied only when that challenge is verified. */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Challenge register(@Valid @RequestBody Register body) {
        String contact = Contacts.normalize(body.contact());
        String hash = passwords.encode(body.password());
        String column = contact.contains("@") ? "email" : "phone";
        db.sql("insert into app_user(id, " + column + ", display_name) values (?,?,?) on conflict do nothing")
                .params(UUID.randomUUID(), contact, body.displayName().trim()).update();
        var pending = db.sql("select id from app_user where " + column + " = ? and password_hash is null")
                .param(contact).query(UUID.class).optional();
        return new Challenge(pending.map(id -> otp.issue(id, contact, "VERIFY", hash)).orElseGet(UUID::randomUUID));
    }

    @PostMapping("/verify")
    Map<String, Boolean> verify(@Valid @RequestBody Verify body) {
        var v = otp.verify(body.challengeId(), body.code(), "VERIFY");
        db.sql("update app_user set password_hash = ?, status = 'ACTIVE' where id = ? and password_hash is null")
                .params(v.pendingPasswordHash(), v.userId()).update();
        audit.success(v.userId(), "ACCOUNT_VERIFIED", "USER", v.userId(), v.userId(), null);
        return Map.of("verified", true);
    }

    private record Account(UUID id, String hash, boolean mfaEnabled, byte[] mfaSecret, boolean locked) {
    }

    /** Not transactional on purpose: failed-attempt counting must persist. */
    @PostMapping("/login")
    Map<String, String> login(@Valid @RequestBody Login body, @RequestHeader(value = "User-Agent", required = false) String ua,
                              HttpServletResponse res) {
        return respond(authenticate(body, ua), res);
    }

    /** Native apps keep the refresh token in the device's secure storage instead of a cookie. */
    @PostMapping("/mobile/login")
    SessionService.Tokens mobileLogin(@Valid @RequestBody Login body,
                                      @RequestHeader(value = "User-Agent", required = false) String ua) {
        return authenticate(body, ua);
    }

    record RefreshToken(@NotBlank String refreshToken) {
    }

    @PostMapping("/mobile/refresh")
    SessionService.Tokens mobileRefresh(@Valid @RequestBody RefreshToken body) {
        return sessions.refresh(body.refreshToken());
    }

    @PostMapping("/mobile/logout")
    void mobileLogout(@Valid @RequestBody RefreshToken body) {
        revokeByToken(body.refreshToken());
    }

    private void revokeByToken(String token) {
        db.sql("update user_session set revoked_at = now(), revoke_reason = 'LOGOUT' where refresh_hash = ? and revoked_at is null")
                .param(Crypto.sha256(token.substring(token.indexOf('.') + 1))).update();
    }

    private SessionService.Tokens authenticate(Login body, String ua) {
        String contact = Contacts.normalize(body.contact());
        var account = db.sql("""
                        select id, password_hash, mfa_enabled, mfa_secret, coalesce(locked_until > now(), false)
                        from app_user where (email = ? or phone = ?) and status = 'ACTIVE'""")
                .params(contact, contact)
                .query((rs, i) -> new Account(rs.getObject(1, UUID.class), rs.getString(2), rs.getBoolean(3),
                        rs.getBytes(4), rs.getBoolean(5)))
                .optional().orElse(null);
        boolean matches = passwords.matches(body.password(), account == null ? dummyHash : account.hash());
        if (account == null || account.locked() || !matches) {
            if (account != null && !account.locked()) {
                failed(account.id());
            }
            throw ApiException.unauthorized("Sign-in failed. Check your details; after 5 failures wait 15 minutes.");
        }
        if (account.mfaEnabled()) {
            if (body.totp() == null || body.totp().isBlank()) {
                throw new ApiException(HttpStatus.UNAUTHORIZED, "MFA_CODE_REQUIRED", "Enter your authenticator code.",
                        "Open your authenticator app.");
            }
            long step = Totp.matchingStep(crypto.decrypt(account.mfaSecret()), body.totp().trim());
            int fresh = step < 0 ? 0 : db.sql("update app_user set mfa_last_step = ? where id = ? and coalesce(mfa_last_step,0) < ?")
                    .params(step, account.id(), step).update();
            if (fresh == 0) {
                failed(account.id());
                throw ApiException.unauthorized("That authenticator code is not valid. Wait for the next one.");
            }
        }
        db.sql("update app_user set failed_attempts = 0, locked_until = null where id = ?").param(account.id()).update();
        var tokens = sessions.start(account.id(), ua, account.mfaEnabled());
        audit.success(account.id(), "SIGNED_IN", "USER", account.id(), account.id(), null);
        return tokens;
    }

    @PostMapping("/refresh")
    Map<String, String> refresh(@CookieValue(value = COOKIE, required = false) String cookie,
                                @RequestHeader("X-Requested-With") String requestedWith, HttpServletResponse res) {
        return respond(sessions.refresh(cookie), res);
    }

    @PostMapping("/logout")
    void logout(@CookieValue(value = COOKIE, required = false) String cookie,
                @RequestHeader("X-Requested-With") String requestedWith, HttpServletResponse res) {
        if (cookie != null) {
            revokeByToken(cookie);
        }
        res.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO));
    }

    @PostMapping("/password/forgot")
    @ResponseStatus(HttpStatus.ACCEPTED)
    Challenge forgot(@Valid @RequestBody Forgot body) {
        String contact = Contacts.normalize(body.contact());
        var user = db.sql("select id from app_user where (email = ? or phone = ?) and status = 'ACTIVE'")
                .params(contact, contact).query(UUID.class).optional();
        return new Challenge(user.map(id -> otp.issue(id, contact, "RESET", null)).orElseGet(UUID::randomUUID));
    }

    /** Resetting the password does not switch off MFA. */
    @PostMapping("/password/reset")
    void reset(@Valid @RequestBody Reset body) {
        var v = otp.verify(body.challengeId(), body.code(), "RESET");
        db.sql("update app_user set password_hash = ?, failed_attempts = 0, locked_until = null where id = ?")
                .params(passwords.encode(body.password()), v.userId()).update();
        sessions.revokeAll(v.userId(), null, "PASSWORD_RESET");
        audit.success(v.userId(), "PASSWORD_RESET", "USER", v.userId(), v.userId(), null);
    }

    private void failed(UUID userId) {
        db.sql("""
                        update app_user set
                          locked_until = case when failed_attempts + 1 >= 5 then now() + interval '15 minutes' else locked_until end,
                          failed_attempts = case when failed_attempts + 1 >= 5 then 0 else failed_attempts + 1 end
                        where id = ?""").param(userId).update();
        audit.denied(userId, "SIGN_IN_FAILED", "USER", userId, userId, null);
    }

    private Map<String, String> respond(SessionService.Tokens tokens, HttpServletResponse res) {
        res.addHeader(HttpHeaders.SET_COOKIE, cookie(tokens.refreshToken(), Duration.ofDays(props.refreshTokenDays())));
        return Map.of("accessToken", tokens.accessToken());
    }

    private String cookie(String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE, value).httpOnly(true).secure(props.cookieSecure()).sameSite("Strict")
                .path("/api/v1/auth").maxAge(maxAge).build().toString();
    }
}
