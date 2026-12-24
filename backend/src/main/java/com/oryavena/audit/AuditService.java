package com.oryavena.audit;

import org.slf4j.MDC;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Append-only. Never pass clinical content, contact details or secrets as arguments. */
@Service
public class AuditService {
    private final JdbcClient db;

    public AuditService(JdbcClient db) {
        this.db = db;
    }

    /** Joins the caller's transaction: the change and its audit record commit together. */
    @Transactional
    public void success(UUID actor, String action, String resourceType, Object resourceId, UUID subject, UUID org) {
        insert(actor, action, resourceType, resourceId, subject, org, "SUCCESS");
    }

    /** Own transaction, so denials survive the caller's rollback. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void denied(UUID actor, String action, String resourceType, Object resourceId, UUID subject, UUID org) {
        insert(actor, action, resourceType, resourceId, subject, org, "DENIED");
    }

    private void insert(UUID actor, String action, String type, Object id, UUID subject, UUID org, String outcome) {
        db.sql("""
                        insert into audit_event(actor_id, action, resource_type, resource_id, subject_user_id, org_id,
                                                outcome, correlation_id)
                        values (?,?,?,?,?,?,?,?)""")
                .params(actor, action, type, id == null ? null : id.toString(), subject, org, outcome,
                        MDC.get("correlationId"))
                .update();
    }
}
