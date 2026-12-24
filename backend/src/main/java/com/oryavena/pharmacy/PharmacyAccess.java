package com.oryavena.pharmacy;

import com.oryavena.common.ApiException;
import com.oryavena.security.CurrentUser;
import com.oryavena.tenancy.AccessPolicy;
import com.oryavena.tenancy.Permission;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Staff may act only for a verified pharmacy, within their organization and branch. */
@Component
public class PharmacyAccess {
    private final JdbcClient db;
    private final AccessPolicy policy;

    public PharmacyAccess(JdbcClient db, AccessPolicy policy) {
        this.db = db;
        this.policy = policy;
    }

    public UUID require(UUID facilityId, Permission permission) {
        var f = db.sql("select org_id, branch_id from listed_facility where id = ? and type = 'PHARMACY'").param(facilityId)
                .query().listOfRows().stream().findFirst().orElseThrow(ApiException::forbidden);
        var grants = policy.require((UUID) f.get("org_id"), permission);
        if (grants.stream().noneMatch(g -> g.branchId() == null || g.branchId().equals(f.get("branch_id")))) {
            throw ApiException.forbidden();
        }
        return CurrentUser.get().userId();
    }
}
