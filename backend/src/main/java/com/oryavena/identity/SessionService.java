package com.oryavena.identity;

import com.oryavena.common.ApiException;
import com.oryavena.common.AppProperties;
import com.oryavena.security.Crypto;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class SessionService {
    public record Tokens(String accessToken, String refreshToken) {
    }

    private final JdbcClient db;
    private final JwtEncoder jwt;
    private final AppProperties props;

    public SessionService(JdbcClient db, JwtEncoder jwt, AppProperties props) {
        this.db = db;
        this.jwt = jwt;
        this.props = props;
    }

    public Tokens start(UUID userId, String userAgent, boolean mfaPassed) {
        UUID sessionId = UUID.randomUUID();
        String secret = Crypto.randomToken();
        db.sql("""
                        insert into user_session(id, user_id, refresh_hash, user_agent, mfa_passed, expires_at)
                        values (?,?,?,?,?, now() + make_interval(days => ?))""")
                .params(sessionId, userId, Crypto.sha256(secret), trim(userAgent), mfaPassed, props.refreshTokenDays())
                .update();
        return new Tokens(access(userId, sessionId), sessionId + "." + secret);
    }

    /** Rotates the refresh token. Reuse of a rotated token revokes the whole session. */
    public Tokens refresh(String refreshToken) {
        int dot = refreshToken == null ? -1 : refreshToken.indexOf('.');
        if (dot < 0) {
            throw ApiException.unauthorized("Please sign in.");
        }
        UUID sessionId;
        try {
            sessionId = UUID.fromString(refreshToken.substring(0, dot));
        } catch (IllegalArgumentException e) {
            throw ApiException.unauthorized("Please sign in.");
        }
        String hash = Crypto.sha256(refreshToken.substring(dot + 1));
        String next = Crypto.randomToken();
        var userId = db.sql("""
                        update user_session s set previous_hash = s.refresh_hash, refresh_hash = ?, last_used_at = now()
                        from app_user u
                        where s.id = ? and s.refresh_hash = ? and s.revoked_at is null and s.expires_at > now()
                          and u.id = s.user_id and u.status = 'ACTIVE'
                        returning s.user_id""")
                .params(Crypto.sha256(next), sessionId, hash).query(UUID.class).optional();
        if (userId.isEmpty()) {
            db.sql("""
                            update user_session set revoked_at = now(), revoke_reason = 'REFRESH_REUSE'
                            where id = ? and previous_hash = ? and revoked_at is null""")
                    .params(sessionId, hash).update();
            throw ApiException.unauthorized("Your session has ended.");
        }
        return new Tokens(access(userId.get(), sessionId), sessionId + "." + next);
    }

    public void revoke(UUID userId, UUID sessionId, String reason) {
        db.sql("update user_session set revoked_at = now(), revoke_reason = ? where id = ? and user_id = ? and revoked_at is null")
                .params(reason, sessionId, userId).update();
    }

    public void revokeAll(UUID userId, UUID exceptSession, String reason) {
        db.sql("""
                        update user_session set revoked_at = now(), revoke_reason = ?
                        where user_id = ? and revoked_at is null and id is distinct from ?""")
                .params(reason, userId, exceptSession).update();
    }

    private String access(UUID userId, UUID sessionId) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().subject(userId.toString()).claim("sid", sessionId.toString())
                .issuedAt(now).expiresAt(now.plus(props.accessTokenMinutes(), ChronoUnit.MINUTES)).build();
        return jwt.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private static String trim(String s) {
        return s == null ? null : s.substring(0, Math.min(s.length(), 200));
    }
}
