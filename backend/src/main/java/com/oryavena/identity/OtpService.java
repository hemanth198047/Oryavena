package com.oryavena.identity;

import com.oryavena.common.ApiException;
import com.oryavena.security.Crypto;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class OtpService {
    public record Verified(UUID userId, String pendingPasswordHash) {
    }

    private final JdbcClient db;
    private final OtpSender sender;

    public OtpService(JdbcClient db, OtpSender sender) {
        this.db = db;
        this.sender = sender;
    }

    public UUID issue(UUID userId, String destination, String purpose, String pendingPasswordHash) {
        int recent = db.sql("select count(*) from otp_challenge where user_id = ? and created_at > now() - interval '15 minutes'")
                .param(userId).query(Integer.class).single();
        UUID id = UUID.randomUUID();
        if (recent >= 5) {
            return id; // silently throttled: the response never reveals account state
        }
        String code = Crypto.sixDigitCode();
        db.sql("""
                        insert into otp_challenge(id, user_id, purpose, code_hash, pending_password_hash, expires_at)
                        values (?,?,?,?,?, now() + interval '10 minutes')""")
                .params(id, userId, purpose, Crypto.sha256(id + code), pendingPasswordHash).update();
        sender.send(destination, code, purpose);
        return id;
    }

    /** Not transactional on purpose: the attempt counter must persist when the code is wrong. */
    public Verified verify(UUID challengeId, String code, String purpose) {
        int counted = db.sql("""
                        update otp_challenge set attempts = attempts + 1
                        where id = ? and purpose = ? and attempts < 5 and consumed_at is null and expires_at > now()""")
                .params(challengeId, purpose).update();
        if (counted == 1) {
            var result = db.sql("""
                            update otp_challenge set consumed_at = now()
                            where id = ? and code_hash = ? and consumed_at is null
                            returning user_id, pending_password_hash""")
                    .params(challengeId, Crypto.sha256(challengeId + code))
                    .query((rs, i) -> new Verified(rs.getObject(1, UUID.class), rs.getString(2)))
                    .optional();
            if (result.isPresent()) {
                return result.get();
            }
        }
        throw ApiException.badRequest("OTP_INVALID", "That code is wrong or has expired. Request a new one if needed.");
    }
}
