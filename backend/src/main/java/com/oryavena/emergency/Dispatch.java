package com.oryavena.emergency;

import com.oryavena.notification.Notifications;
import com.oryavena.security.Crypto;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Offers a request to the nearest operators that have a suitable, checked and free vehicle. A request is not a
 * confirmation: it stays REQUESTED until a dispatcher accepts, and becomes UNFULFILLED when nobody is left to ask.
 * The radius, offer time and number of operators asked at once are placeholders.
 */
@Component
public class Dispatch {
    public static final int RADIUS_KM = 30, OFFER_SECONDS = 90, AT_ONCE = 3;
    static final String ACTIVE = "('REQUESTED','ACCEPTED','EN_ROUTE','ARRIVED','TRANSPORTING')";
    static final String SUITS = """
            (v.type = :type or (:type = 'BASIC' and v.type = 'ADVANCED')
             or (:type = 'PATIENT_TRANSPORT' and v.type in ('BASIC','ADVANCED')))""";

    private final JdbcClient db;
    private final Notifications notifications;
    private final Crypto crypto;

    public Dispatch(JdbcClient db, Notifications notifications, Crypto crypto) {
        this.db = db;
        this.notifications = notifications;
        this.crypto = crypto;
    }

    static String km(String lat, String lng, String lat2, String lng2) {
        return "6371 * 2 * asin(sqrt(power(sin(radians(%1$s - %3$s) / 2), 2) + cos(radians(%3$s)) * cos(radians(%1$s)) * power(sin(radians(%2$s - %4$s) / 2), 2)))"
                .formatted(lat, lng, lat2, lng2);
    }

    String open(byte[] value) {
        return value == null ? null : new String(crypto.decrypt(value), StandardCharsets.UTF_8);
    }

    byte[] seal(String value) {
        return value == null || value.isBlank() ? null : crypto.encrypt(value.strip().getBytes(StandardCharsets.UTF_8));
    }

    void event(UUID requestId, UUID actor, String event, String note) {
        db.sql("insert into trip_event(request_id, actor_id, event, note) values (?,?,?,?)")
                .params(requestId, actor, event, note).update();
    }

    void tellStaff(UUID orgId, List<String> roles, String message, String link) {
        db.sql("select user_id from membership where org_id = :org and status = 'ACTIVE' and role in (:roles)")
                .param("org", orgId).param("roles", roles).query(UUID.class).list()
                .forEach(u -> notifications.send(u, message, link));
    }

    void tellRequester(UUID requestId, String message) {
        db.sql("select created_by from ambulance_request where id = ? and created_by is not null").param(requestId)
                .query(UUID.class).list().forEach(u -> notifications.send(u, message, "/emergency"));
    }

    void tellUser(UUID userId, String message, String link) {
        notifications.send(userId, message, link);
    }

    /** Asks the next operators, or gives up and says so. Call only while the request is REQUESTED. */
    void offer(UUID requestId) {
        var next = db.sql("""
                        select v.org_id from ambulance_request r join ambulance_vehicle v on v.status = 'VERIFIED' and v.available
                             and v.documents_valid_until >= (now() at time zone 'Asia/Kolkata')::date
                        join organization o on o.id = v.org_id and o.status = 'ACTIVE'
                        where r.id = :id and %s and %s <= %d
                          and not exists (select 1 from dispatch_offer f where f.request_id = r.id and f.org_id = v.org_id)
                        group by v.org_id order by min(%s) limit %d"""
                        .formatted(SUITS.replace(":type", "r.type_needed"), km("v.base_lat", "v.base_lng", "r.lat", "r.lng"), RADIUS_KM,
                                km("v.base_lat", "v.base_lng", "r.lat", "r.lng"), AT_ONCE))
                .param("id", requestId).query(UUID.class).list();
        for (UUID org : next) {
            db.sql("insert into dispatch_offer(request_id, org_id, expires_at) values (?,?, now() + make_interval(secs => ?))")
                    .params(requestId, org, OFFER_SECONDS).update();
            tellStaff(org, List.of("AMBULANCE_DISPATCHER", "ORG_ADMIN", "BRANCH_ADMIN"), "URGENT: ambulance request waiting", "/dispatch");
        }
        if (next.isEmpty() && db.sql("select count(*) from dispatch_offer where request_id = ? and status = 'OFFERED'")
                .param(requestId).query(Integer.class).single() == 0) {
            db.sql("update ambulance_request set status = 'UNFULFILLED' where id = ? and status = 'REQUESTED'").param(requestId).update();
            event(requestId, null, "UNFULFILLED", null);
            tellRequester(requestId, "No ambulance accepted your request. Call 108 or 112 now");
        }
    }

    @Scheduled(fixedDelay = 15_000)
    @Transactional
    public void expireOffers() {
        db.sql("update dispatch_offer set status = 'EXPIRED' where status = 'OFFERED' and expires_at < now()").update();
        db.sql("""
                        select r.id from ambulance_request r where r.status = 'REQUESTED' and not exists
                          (select 1 from dispatch_offer f where f.request_id = r.id and f.status = 'OFFERED') for update skip locked""")
                .query(UUID.class).list().forEach(this::offer);
    }
}
