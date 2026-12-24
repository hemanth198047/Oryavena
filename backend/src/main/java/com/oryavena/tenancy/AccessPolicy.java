package com.oryavena.tenancy;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.security.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/** The single place organization access is decided. Tenant context comes from memberships, never the client. */
@Service
public class AccessPolicy {
    /** branchId is null when the permission applies to the whole organization. */
    public record Grant(Role role, UUID branchId) {
    }

    private final JdbcClient db;
    private final AuditService audit;

    public AccessPolicy(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    public List<Grant> require(UUID orgId, Permission permission) {
        CurrentUser u = CurrentUser.get();
        List<Grant> grants = db.sql("""
                        select m.role, m.branch_id from membership m join organization o on o.id = m.org_id
                        where m.org_id = ? and m.user_id = ? and m.status = 'ACTIVE'
                          and (o.status = 'ACTIVE' or ? in ('ORG_READ'))""")
                .params(orgId, u.userId(), permission.name())
                .query((rs, i) -> new Grant(Role.valueOf(rs.getString(1)), rs.getObject(2, UUID.class)))
                .list().stream().filter(g -> g.role().has(permission)).toList();
        if (grants.isEmpty()) {
            audit.denied(u.userId(), "ACCESS_" + permission, "ORGANIZATION", orgId, null, orgId);
            throw ApiException.forbidden();
        }
        if (permission.requiresMfa() && !u.mfa()) {
            throw mfaRequired();
        }
        return grants;
    }

    public CurrentUser requirePlatformAdmin() {
        CurrentUser u = CurrentUser.get();
        if (!u.platformAdmin()) {
            audit.denied(u.userId(), "PLATFORM_ADMIN", "PLATFORM", null, null, null);
            throw ApiException.forbidden();
        }
        if (!u.mfa()) {
            throw mfaRequired();
        }
        return u;
    }

    private static ApiException mfaRequired() {
        return new ApiException(HttpStatus.FORBIDDEN, "MFA_REQUIRED", "This action needs two-step sign-in.",
                "Turn on two-step sign-in under Security.");
    }
}
