package com.oryavena.tenancy;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.identity.Contacts;
import com.oryavena.security.Crypto;
import com.oryavena.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class OrganizationController {
    record NewOrganization(@NotBlank @Size(max = 160) String name,
                           @NotNull @Pattern(regexp = "CLINIC|HOSPITAL|PHARMACY|LABORATORY|AMBULANCE|HOMECARE|THERAPY|CORPORATE") String type,
                           @NotBlank @Size(max = 80) String city) {
    }
    record NewBranch(@NotBlank @Size(max = 160) String name, @NotBlank @Size(max = 80) String city,
                     @Size(max = 300) String address) {
    }
    record Invite(@NotBlank String contact, @NotNull Role role, UUID branchId) {
    }
    record Accept(@NotBlank String token) {
    }

    private final JdbcClient db;
    private final AccessPolicy access;
    private final AuditService audit;

    public OrganizationController(JdbcClient db, AccessPolicy access, AuditService audit) {
        this.db = db;
        this.access = access;
        this.audit = audit;
    }

    /** New tenants start PENDING until a platform administrator approves them. */
    @PostMapping("/organizations")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, UUID> create(@Valid @RequestBody NewOrganization body) {
        UUID me = CurrentUser.get().userId();
        UUID id = UUID.randomUUID();
        db.sql("insert into organization(id, name, type, created_by) values (?,?,?,?)")
                .params(id, body.name().trim(), body.type(), me).update();
        db.sql("insert into branch(id, org_id, name, city) values (?,?,?,?)")
                .params(UUID.randomUUID(), id, "Main", body.city().trim()).update();
        db.sql("insert into membership(id, org_id, user_id, role) values (?,?,?,'ORG_ADMIN')")
                .params(UUID.randomUUID(), id, me).update();
        audit.success(me, "ORGANIZATION_CREATED", "ORGANIZATION", id, null, id);
        return Map.of("id", id);
    }

    @GetMapping("/organizations")
    List<Map<String, Object>> mine() {
        return db.sql("""
                        select o.id, o.name, o.type, o.status, o.status_reason "statusReason",
                               string_agg(m.role, ',' order by m.role) roles
                        from organization o join membership m on m.org_id = o.id
                        where m.user_id = ? and m.status = 'ACTIVE' group by o.id order by o.name""")
                .param(CurrentUser.get().userId()).query().listOfRows();
    }

    @GetMapping("/organizations/{orgId}/branches")
    List<Map<String, Object>> branches(@PathVariable UUID orgId) {
        access.require(orgId, Permission.ORG_READ);
        return db.sql("select id, name, city, address, active from branch where org_id = ? order by name")
                .param(orgId).query().listOfRows();
    }

    @PostMapping("/organizations/{orgId}/branches")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, UUID> addBranch(@PathVariable UUID orgId, @Valid @RequestBody NewBranch body) {
        access.require(orgId, Permission.BRANCH_MANAGE);
        UUID id = UUID.randomUUID();
        db.sql("insert into branch(id, org_id, name, city, address) values (?,?,?,?,?)")
                .params(id, orgId, body.name().trim(), body.city().trim(), body.address()).update();
        audit.success(CurrentUser.get().userId(), "BRANCH_CREATED", "BRANCH", id, null, orgId);
        return Map.of("id", id);
    }

    @GetMapping("/organizations/{orgId}/members")
    List<Map<String, Object>> members(@PathVariable UUID orgId) {
        var grants = access.require(orgId, Permission.MEMBER_READ);
        boolean wholeOrg = grants.stream().anyMatch(g -> g.branchId() == null);
        UUID[] branches = grants.stream().map(AccessPolicy.Grant::branchId).filter(b -> b != null).toArray(UUID[]::new);
        return db.sql("""
                        select m.id, u.display_name "displayName", m.role, m.branch_id "branchId", m.status
                        from membership m join app_user u on u.id = m.user_id
                        where m.org_id = ? and m.status = 'ACTIVE' and (? or m.branch_id = any(?))
                        order by u.display_name""")
                .params(orgId, wholeOrg, branches).query().listOfRows();
    }

    /** Returns a one-time link token to hand to the invitee; only its hash is stored. */
    @PostMapping("/organizations/{orgId}/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, String> invite(@PathVariable UUID orgId, @Valid @RequestBody Invite body) {
        requireMayManage(orgId, body.role(), body.branchId());
        if (body.branchId() != null && db.sql("select count(*) from branch where id = ? and org_id = ?")
                .params(body.branchId(), orgId).query(Integer.class).single() == 0) {
            throw ApiException.notFound("Branch");
        }
        String token = Crypto.randomToken();
        UUID id = UUID.randomUUID();
        UUID me = CurrentUser.get().userId();
        db.sql("""
                        insert into invitation(id, org_id, branch_id, contact, role, token_hash, invited_by, expires_at)
                        values (?,?,?,?,?,?,?, now() + interval '7 days')""")
                .params(id, orgId, body.branchId(), Contacts.normalize(body.contact()), body.role().name(),
                        Crypto.sha256(token), me).update();
        audit.success(me, "MEMBER_INVITED", "INVITATION", id, null, orgId);
        return Map.of("token", token);
    }

    private record Pending(UUID id, UUID orgId, UUID branchId, String role) {
    }

    /** The signed-in account must own the contact that was invited. */
    @PostMapping("/invitations/accept")
    @Transactional
    void accept(@Valid @RequestBody Accept body) {
        UUID me = CurrentUser.get().userId();
        Pending inv = db.sql("""
                        update invitation i set accepted_at = now() from app_user u
                        where i.token_hash = ? and u.id = ? and (i.contact = u.email or i.contact = u.phone)
                          and i.accepted_at is null and i.revoked_at is null and i.expires_at > now()
                        returning i.id, i.org_id, i.branch_id, i.role""")
                .params(Crypto.sha256(body.token().trim()), me)
                .query((rs, n) -> new Pending(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getString(4)))
                .optional().orElseThrow(() -> ApiException.badRequest("INVITE_INVALID",
                        "This invitation is not valid for your account. Ask for a new one."));
        db.sql("insert into membership(id, org_id, branch_id, user_id, role) values (?,?,?,?,?) on conflict do nothing")
                .params(UUID.randomUUID(), inv.orgId(), inv.branchId(), me, inv.role()).update();
        audit.success(me, "INVITATION_ACCEPTED", "INVITATION", inv.id(), null, inv.orgId());
    }

    private record Member(String role, UUID branchId, UUID userId) {
    }

    @DeleteMapping("/organizations/{orgId}/members/{membershipId}")
    @Transactional
    void remove(@PathVariable UUID orgId, @PathVariable UUID membershipId) {
        access.require(orgId, Permission.MEMBER_MANAGE);
        // Serialises concurrent removals so two admins cannot remove each other and leave none.
        db.sql("select id from organization where id = ? for update").param(orgId).query(UUID.class).single();
        Member m = db.sql("select role, branch_id, user_id from membership where id = ? and org_id = ? and status = 'ACTIVE'")
                .params(membershipId, orgId)
                .query((rs, n) -> new Member(rs.getString(1), rs.getObject(2, UUID.class), rs.getObject(3, UUID.class)))
                .optional().orElseThrow(() -> ApiException.notFound("Member"));
        requireMayManage(orgId, Role.valueOf(m.role()), m.branchId());
        if (m.role().equals("ORG_ADMIN") && db.sql("select count(*) from membership where org_id = ? and role = 'ORG_ADMIN' and status = 'ACTIVE'")
                .param(orgId).query(Integer.class).single() == 1) {
            throw ApiException.conflict("LAST_ADMIN", "An organization needs at least one administrator.",
                    "Invite another administrator first.");
        }
        db.sql("update membership set status = 'REMOVED', removed_at = now() where id = ?").param(membershipId).update();
        audit.success(CurrentUser.get().userId(), "MEMBER_REMOVED", "MEMBERSHIP", membershipId, m.userId(), orgId);
    }

    /** Branch administrators manage non-administrative staff of their own branch only. */
    private void requireMayManage(UUID orgId, Role target, UUID targetBranch) {
        var grants = access.require(orgId, Permission.MEMBER_MANAGE);
        boolean orgAdmin = grants.stream().anyMatch(g -> g.role() == Role.ORG_ADMIN);
        boolean ownBranch = !target.administrative() && targetBranch != null
                && grants.stream().anyMatch(g -> targetBranch.equals(g.branchId()));
        if (!orgAdmin && !ownBranch) {
            throw ApiException.forbidden();
        }
    }
}
