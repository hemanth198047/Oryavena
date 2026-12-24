package com.oryavena.payment;

import com.oryavena.common.ApiException;
import com.oryavena.common.AppProperties;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

/** Money state changes. An online payment becomes PAID only through a correctly signed provider event. */
@Service
public class Payments {
    private final JdbcClient db;
    private final AppProperties props;
    private final PaymentGateway gateway;

    public Payments(JdbcClient db, AppProperties props, Environment env) {
        this.db = db;
        this.props = props;
        this.gateway = "sandbox".equals(props.paymentProvider()) ? sandbox(props, env) : null;
    }

    private static PaymentGateway sandbox(AppProperties props, Environment env) {
        if (env.acceptsProfiles(Profiles.of("prod"))) {
            throw new IllegalStateException("The sandbox payment provider must not be used in production");
        }
        if (props.paymentWebhookSecret() == null || props.paymentWebhookSecret().length() < 32) {
            throw new IllegalStateException("ORYAVENA_PAYMENT_WEBHOOK_SECRET must be at least 32 characters");
        }
        return new PaymentGateway() {
            public String name() {
                return "sandbox";
            }

            public String createOrder(UUID paymentId, long amountMinor) {
                return "sbx_" + paymentId;
            }
        };
    }

    public Optional<PaymentGateway> gateway() {
        return Optional.ofNullable(gateway);
    }

    public String sign(String body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(props.paymentWebhookSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public boolean signatureValid(String body, String signature) {
        return gateway != null && signature != null
                && MessageDigest.isEqual(sign(body).getBytes(StandardCharsets.UTF_8), signature.getBytes(StandardCharsets.UTF_8));
    }

    /** Safe to receive twice. The amount must match what was asked for. */
    @Transactional
    public void apply(String eventId, String providerRef, boolean paid, long amountMinor) {
        String provider = gateway().orElseThrow().name();
        if (db.sql("insert into payment_event(provider, event_id) values (?,?) on conflict do nothing")
                .params(provider, eventId).update() == 0) {
            return;
        }
        var payment = db.sql("select id, amount_minor from payment where provider = ? and provider_ref = ? for update")
                .params(provider, providerRef).query().listOfRows();
        if (payment.isEmpty() || ((Number) payment.getFirst().get("amount_minor")).longValue() != amountMinor) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PAYMENT_MISMATCH", "The event does not match an order.", "");
        }
        Object id = payment.getFirst().get("id");
        if (!paid) {
            db.sql("update payment set status = 'FAILED' where id = ? and status = 'PENDING'").param(id).update();
            return;
        }
        // Money that arrives after the visit was cancelled, or for an abandoned order, has to go back.
        db.sql("""
                        update payment p set paid_at = now(), receipt_no = nextval('receipt_number'),
                          status = case when p.status = 'PENDING' and a.status <> 'CANCELLED' then 'PAID' else 'REFUND_DUE' end
                        from appointment a where p.id = ? and a.id = p.appointment_id and p.status in ('PENDING','FAILED')""")
                .param(id).update();
    }

    /**
     * Called when an appointment is cancelled. Clinic cancellations are always refundable; patient ones only
     * before the cut-off. Refunds are then made by the clinic and marked; nothing moves money automatically.
     */
    public void onCancelled(UUID appointmentId, boolean byProvider) {
        db.sql("update payment set status = 'FAILED' where appointment_id = ? and status = 'PENDING'").param(appointmentId).update();
        db.sql("""
                        update payment p set status = 'REFUND_DUE' from appointment a
                        where p.appointment_id = ? and a.id = p.appointment_id and p.status = 'PAID'
                          and (? or a.starts_at - now() >= make_interval(hours => ?))""")
                .params(appointmentId, byProvider, props.refundCutoffHours()).update();
    }
}
