package com.oryavena.patient;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.security.CurrentUser;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The only route to a patient's data. Evaluated on every request, so revocation, expiry and a child's
 * eighteenth birthday take effect immediately. Delegates never see confidential items.
 */
@Service
public class PatientAccess {
    public enum Relation { SELF, GUARDIAN, DELEGATE }

    public record Access(UUID userId, UUID patientId, Relation relation, UUID subjectUserId) {
        public boolean seesConfidential() {
            return relation != Relation.DELEGATE;
        }
    }

    /** True while a guardian still has authority over the patient aliased {@code p}. */
    public static final String MINOR = "p.date_of_birth > (now() at time zone 'Asia/Kolkata')::date - interval '18 years'";

    private final JdbcClient db;
    private final AuditService audit;

    public PatientAccess(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    public Access read(UUID patientId, Scope scope) {
        Access a = resolve(patientId, scope, false);
        if (a.relation() != Relation.SELF) {
            audit.success(a.userId(), "RECORD_VIEWED_" + scope, "PATIENT", patientId, a.subjectUserId(), null);
        }
        return a;
    }

    public Access write(UUID patientId, Scope scope) {
        return resolve(patientId, scope, true);
    }

    /** Like {@link #read}, but returns empty instead of recording a denial: for optional page sections. */
    public Optional<Access> readIfAllowed(UUID patientId, Scope scope) {
        return find(CurrentUser.get().userId(), patientId, scope, false).map(a -> read(patientId, scope));
    }

    /** For sharing and card management: only the person, or a guardian of a minor. */
    public Access manage(UUID patientId) {
        Access a = resolve(patientId, Scope.PROFILE, false);
        if (a.relation() == Relation.DELEGATE) {
            throw deny(a.userId(), patientId);
        }
        return a;
    }

    private Access resolve(UUID patientId, Scope scope, boolean write) {
        UUID me = CurrentUser.get().userId();
        // Unknown id and no access look identical, so identifiers cannot be probed.
        return find(me, patientId, scope, write).orElseThrow(() -> deny(me, patientId));
    }

    private Optional<Access> find(UUID me, UUID patientId, Scope scope, boolean write) {
        return db.sql("""
                        select case
                            when p.owner_user_id = :me then 'SELF'
                            when exists (select 1 from patient_guardian g where g.patient_id = p.id and g.user_id = :me
                                         and g.ended_at is null and %1$s) then 'GUARDIAN'
                            when exists (select 1 from delegation d where d.patient_id = p.id and d.grantee_user_id = :me
                                         and d.revoked_at is null and d.accepted_at is not null and d.expires_at > now()
                                         and :scope = any(d.scopes) and (d.can_write or not :write)
                                         and (d.grantor_user_id = p.owner_user_id or exists (
                                              select 1 from patient_guardian g where g.patient_id = p.id
                                              and g.user_id = d.grantor_user_id and g.ended_at is null and %1$s)))
                                then 'DELEGATE'
                          end relation,
                          coalesce(p.owner_user_id, p.created_by) subject
                        from patient p where p.id = :patient""".formatted(MINOR))
                .param("me", me).param("scope", scope.name()).param("write", write).param("patient", patientId)
                .query((rs, i) -> rs.getString("relation") == null ? null
                        : new Access(me, patientId, Relation.valueOf(rs.getString("relation")),
                        rs.getObject("subject", UUID.class)))
                .list().stream().filter(Objects::nonNull).findFirst();
    }

    private ApiException deny(UUID me, UUID patientId) {
        audit.denied(me, "RECORD_ACCESS", "PATIENT", patientId, null, null);
        return ApiException.forbidden();
    }
}
