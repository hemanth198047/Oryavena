package com.oryavena.care;

import com.oryavena.common.ApiException;
import com.oryavena.security.CurrentUser;
import com.oryavena.tenancy.AccessPolicy;
import com.oryavena.tenancy.Permission;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/** Organization permission, narrowed to the branch for branch-scoped staff. */
@Service
public class CareAccess {
    private final JdbcClient db;
    private final AccessPolicy policy;

    public CareAccess(JdbcClient db, AccessPolicy policy) {
        this.db = db;
        this.policy = policy;
    }

    public UUID require(UUID orgId, UUID branchId, Permission permission) {
        var grants = policy.require(orgId, permission);
        if (grants.stream().noneMatch(g -> g.branchId() == null || g.branchId().equals(branchId))) {
            throw ApiException.forbidden();
        }
        return CurrentUser.get().userId();
    }

    /** Straight-line distance. */
    static double km(double lat1, double lng1, double lat2, double lng2) {
        double a = Math.pow(Math.sin(Math.toRadians(lat2 - lat1) / 2), 2) + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2)) * Math.pow(Math.sin(Math.toRadians(lng2 - lng1) / 2), 2);
        return 12742 * Math.asin(Math.sqrt(a));
    }

    /** Branches the caller may act in; null entry means every branch. */
    public List<UUID> branches(UUID orgId, Permission permission) {
        var grants = policy.require(orgId, permission);
        if (grants.stream().anyMatch(g -> g.branchId() == null)) {
            return db.sql("select id from branch where org_id = ?").param(orgId).query(UUID.class).list();
        }
        return grants.stream().map(AccessPolicy.Grant::branchId).distinct().toList();
    }

    public void branchExists(UUID orgId, UUID branchId) {
        if (db.sql("select count(*) from branch where id = ? and org_id = ?").params(branchId, orgId).query(Integer.class).single() == 0) {
            throw ApiException.notFound("Branch");
        }
    }

    /** A current platform check for this discipline and an active membership that allows care work. */
    public boolean qualified(UUID orgId, UUID userId, String discipline) {
        return db.sql("""
                        select count(*) from care_worker w join membership m on m.user_id = w.user_id
                        where w.user_id = ? and w.discipline = ? and w.status = 'VERIFIED' and m.org_id = ? and m.status = 'ACTIVE'
                          and m.role in ('THERAPIST','CARE_WORKER')""")
                .params(userId, discipline, orgId).query(Integer.class).single() > 0;
    }
}
