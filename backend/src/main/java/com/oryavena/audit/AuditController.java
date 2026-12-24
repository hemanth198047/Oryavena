package com.oryavena.audit;

import com.oryavena.security.CurrentUser;
import com.oryavena.tenancy.AccessPolicy;
import com.oryavena.tenancy.Permission;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class AuditController {
    private static final String SELECT = """
            select a.id, a.at, a.action, a.resource_type "resourceType", a.outcome, u.display_name "actorName"
            from audit_event a left join app_user u on u.id = a.actor_id
            """;
    private final JdbcClient db;
    private final AccessPolicy access;

    public AuditController(JdbcClient db, AccessPolicy access) {
        this.db = db;
        this.access = access;
    }

    /** Who did what concerning me. */
    @GetMapping("/me/access-history")
    List<Map<String, Object>> mine(@RequestParam(defaultValue = "" + Long.MAX_VALUE) long before) {
        UUID me = CurrentUser.get().userId();
        return db.sql(SELECT + " where (a.subject_user_id = ? or a.actor_id = ?) and a.id < ? order by a.id desc limit 50")
                .params(me, me, before).query().listOfRows();
    }

    @GetMapping("/organizations/{orgId}/audit")
    List<Map<String, Object>> organization(@PathVariable UUID orgId,
                                           @RequestParam(defaultValue = "" + Long.MAX_VALUE) long before) {
        access.require(orgId, Permission.AUDIT_READ);
        return db.sql(SELECT + " where a.org_id = ? and a.id < ? order by a.id desc limit 50")
                .params(orgId, before).query().listOfRows();
    }
}
