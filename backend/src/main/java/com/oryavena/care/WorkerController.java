package com.oryavena.care;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.notification.Notifications;
import com.oryavena.security.CurrentUser;
import com.oryavena.tenancy.AccessPolicy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/** Therapists and care workers state their credential; a platform administrator checks it. */
@RestController
@RequestMapping("/api/v1")
public class WorkerController {
    record Credential(@NotNull @Pattern(regexp = "PHYSIOTHERAPY|OCCUPATIONAL|SPEECH|MENTAL_HEALTH|NUTRITION|YOGA_NATUROPATHY|AYURVEDA|ELDER_COMPANION") String discipline,
                      @NotBlank @Size(max = 200) String qualification, @NotBlank @Size(max = 100) String licence) {
    }
    record Decision(@NotNull @Pattern(regexp = "VERIFIED|SUSPENDED") String decision, @NotBlank @Size(max = 300) String reason) {
    }

    private final JdbcClient db;
    private final AccessPolicy policy;
    private final AuditService audit;
    private final Notifications notifications;

    public WorkerController(JdbcClient db, AccessPolicy policy, AuditService audit, Notifications notifications) {
        this.db = db;
        this.policy = policy;
        this.audit = audit;
        this.notifications = notifications;
    }

    @GetMapping("/care/credentials")
    List<Map<String, Object>> mine() {
        return db.sql("""
                        select id, discipline, qualification, licence, status, status_reason "reason" from care_worker
                        where user_id = ? order by discipline""").param(CurrentUser.get().userId()).query().listOfRows();
    }

    /** A changed credential goes back to unchecked. */
    @PostMapping("/care/credentials")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void submit(@Valid @RequestBody Credential c) {
        db.sql("""
                        insert into care_worker(id, user_id, discipline, qualification, licence) values (?,?,?,?,?)
                        on conflict (user_id, discipline) do update set qualification = excluded.qualification,
                          licence = excluded.licence, status = 'PENDING', status_reason = null, submitted_at = now()""")
                .params(UUID.randomUUID(), CurrentUser.get().userId(), c.discipline(), c.qualification().trim(), c.licence().trim()).update();
    }

    @GetMapping("/platform/care-workers")
    List<Map<String, Object>> queue() {
        policy.requirePlatformAdmin();
        return db.sql("""
                        select w.id, u.display_name "name", w.discipline, w.qualification, w.licence, w.status
                        from care_worker w join app_user u on u.id = w.user_id order by (w.status <> 'PENDING'), w.submitted_at""")
                .query().listOfRows();
    }

    @PostMapping("/platform/care-workers/{id}/decision")
    @Transactional
    void decide(@PathVariable UUID id, @Valid @RequestBody Decision d) {
        var me = policy.requirePlatformAdmin();
        UUID user = db.sql("update care_worker set status = ?, status_reason = ? where id = ? returning user_id")
                .params(d.decision(), d.reason().trim(), id).query(UUID.class).optional()
                .orElseThrow(() -> ApiException.notFound("Credential"));
        audit.success(me.userId(), "CARE_WORKER_" + d.decision(), "CARE_WORKER", id, user, null);
        notifications.send(user, "Your care credential was " + (d.decision().equals("VERIFIED") ? "checked." : "suspended."), "/care-work");
    }
}
