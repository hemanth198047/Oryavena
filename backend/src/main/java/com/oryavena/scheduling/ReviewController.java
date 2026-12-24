package com.oryavena.scheduling;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.security.CurrentUser;
import com.oryavena.tenancy.AccessPolicy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/** Verified-visit reviews with moderation and disputes. Ratings never change search order. */
@RestController
@RequestMapping("/api/v1")
public class ReviewController {
    record Dispute(@NotBlank @Size(min = 10, max = 500) String reason) {
    }
    record Moderation(@NotNull @Pattern(regexp = "PUBLISHED|HIDDEN") String status, @NotBlank @Size(max = 500) String reason) {
    }

    private final JdbcClient db;
    private final AccessPolicy access;
    private final AuditService audit;

    public ReviewController(JdbcClient db, AccessPolicy access, AuditService audit) {
        this.db = db;
        this.access = access;
        this.audit = audit;
    }

    /** Reviewers are anonymous; no average is shown below three reviews. */
    @GetMapping("/public/doctors/{doctorId}/reviews")
    Map<String, Object> published(@PathVariable UUID doctorId) {
        Map<String, Object> out = new LinkedHashMap<>(db.sql("""
                        select count(*) "count", case when count(*) >= 3 then round(avg(r.rating), 1) end "average"
                        from review r join listed_practitioner p on p.id = r.practitioner_id
                        where p.id = ? and r.status in ('PUBLISHED','DISPUTED')""").param(doctorId).query().singleRow());
        out.put("reviews", db.sql("""
                        select r.id, r.rating, r.comment, to_char(r.created_at, 'Mon YYYY') "month"
                        from review r join listed_practitioner p on p.id = r.practitioner_id
                        where p.id = ? and r.status in ('PUBLISHED','DISPUTED') order by r.created_at desc limit 50""")
                .param(doctorId).query().listOfRows());
        return out;
    }

    @GetMapping("/practitioner/reviews")
    List<Map<String, Object>> mine() {
        return db.sql("""
                        select r.id, r.rating, r.comment, r.status from review r join practitioner p on p.id = r.practitioner_id
                        where p.user_id = ? and r.status <> 'PENDING' order by r.created_at desc limit 100""")
                .param(CurrentUser.get().userId()).query().listOfRows();
    }

    @PostMapping("/practitioner/reviews/{id}/dispute")
    @Transactional
    void dispute(@PathVariable UUID id, @Valid @RequestBody Dispute body) {
        UUID me = CurrentUser.get().userId();
        if (db.sql("""
                        update review r set status = 'DISPUTED', dispute_reason = ? from practitioner p
                        where r.id = ? and p.id = r.practitioner_id and p.user_id = ? and r.status = 'PUBLISHED'""")
                .params(body.reason(), id, me).update() == 0) {
            throw ApiException.conflict("NOT_DISPUTABLE", "This review cannot be disputed.", "Refresh the list.");
        }
        audit.success(me, "REVIEW_DISPUTED", "REVIEW", id, me, null);
    }

    @GetMapping("/platform/reviews")
    List<Map<String, Object>> queue() {
        access.requirePlatformAdmin();
        return db.sql("""
                        select r.id, r.rating, r.comment, r.status, r.dispute_reason "disputeReason", p.display_name "doctor"
                        from review r join practitioner p on p.id = r.practitioner_id
                        where r.status in ('PENDING','DISPUTED') order by r.created_at limit 200""").query().listOfRows();
    }

    @PostMapping("/platform/reviews/{id}")
    @Transactional
    void moderate(@PathVariable UUID id, @Valid @RequestBody Moderation m) {
        UUID me = access.requirePlatformAdmin().userId();
        if (db.sql("""
                        update review r set status = ?, moderation_reason = ? from practitioner p
                        where r.id = ? and p.id = r.practitioner_id and p.user_id <> ? and r.status in ('PENDING','DISPUTED')""")
                .params(m.status(), m.reason(), id, me).update() == 0) {
            throw ApiException.conflict("STALE", "This review is no longer waiting.", "Refresh the queue.");
        }
        audit.success(me, "REVIEW_" + m.status(), "REVIEW", id, null, null);
    }
}
