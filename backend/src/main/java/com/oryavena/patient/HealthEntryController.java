package com.oryavena.patient;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.*;

/** Self-reported history. Every change adds a version; nothing is overwritten or deleted. */
@RestController
@RequestMapping("/api/v1/patients/{patientId}/entries")
public class HealthEntryController {
    record Entry(@NotNull @Pattern(regexp = "ALLERGY|ADVERSE_REACTION|CONDITION|SURGERY|MEDICATION|VACCINATION|FAMILY_HISTORY|PREGNANCY|ACCESSIBILITY") String type,
                 @NotBlank @Size(max = 200) String title, @Size(max = 2000) String details,
                 @PastOrPresent LocalDate eventDate, @Pattern(regexp = "MILD|MODERATE|SEVERE") String severity,
                 boolean confidential) {
    }
    record Change(@Min(1) int version, @NotBlank @Size(max = 200) String title, @Size(max = 2000) String details,
                  @PastOrPresent LocalDate eventDate, @Pattern(regexp = "MILD|MODERATE|SEVERE") String severity,
                  @NotNull @Pattern(regexp = "ACTIVE|RESOLVED|ENTERED_IN_ERROR") String status,
                  @NotBlank @Size(max = 300) String reason) {
    }

    private final JdbcClient db;
    private final PatientAccess access;
    private final AuditService audit;

    public HealthEntryController(JdbcClient db, PatientAccess access, AuditService audit) {
        this.db = db;
        this.access = access;
        this.audit = audit;
    }

    @GetMapping
    List<Map<String, Object>> list(@PathVariable UUID patientId) {
        var a = access.read(patientId, Scope.HEALTH);
        return db.sql("""
                        select e.id, e.type, e.confidential, v.version, v.title, v.details, v.event_date "eventDate",
                               v.severity, v.status, v.source, v.created_at "updatedAt"
                        from health_entry e join health_entry_version v on v.entry_id = e.id and v.version = e.current_version
                        where e.patient_id = ? and (? or not e.confidential)
                        order by e.type, v.created_at desc""")
                .params(patientId, a.seesConfidential()).query().listOfRows();
    }

    @GetMapping("/{entryId}/versions")
    List<Map<String, Object>> versions(@PathVariable UUID patientId, @PathVariable UUID entryId) {
        var a = access.read(patientId, Scope.HEALTH);
        return db.sql("""
                        select v.version, v.title, v.details, v.event_date "eventDate", v.severity, v.status,
                               v.change_reason "reason", v.created_at "createdAt", u.display_name "author"
                        from health_entry e join health_entry_version v on v.entry_id = e.id
                        join app_user u on u.id = v.author_user_id
                        where e.id = ? and e.patient_id = ? and (? or not e.confidential) order by v.version desc""")
                .params(entryId, patientId, a.seesConfidential()).query().listOfRows();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, UUID> add(@PathVariable UUID patientId, @Valid @RequestBody Entry body) {
        var a = access.write(patientId, Scope.HEALTH);
        boolean confidential = body.confidential() || body.type().equals("PREGNANCY");
        if (confidential && !a.seesConfidential()) {
            throw ApiException.forbidden();
        }
        UUID id = UUID.randomUUID();
        db.sql("insert into health_entry(id, patient_id, type, confidential) values (?,?,?,?)")
                .params(id, patientId, body.type(), confidential).update();
        version(id, 1, body.title(), body.details(), body.eventDate(), body.severity(), "ACTIVE", a.userId(), null);
        audit.success(a.userId(), "HEALTH_ENTRY_ADDED", "HEALTH_ENTRY", id, a.subjectUserId(), null);
        return Map.of("id", id);
    }

    @PutMapping("/{entryId}")
    @Transactional
    void change(@PathVariable UUID patientId, @PathVariable UUID entryId, @Valid @RequestBody Change body) {
        var a = access.write(patientId, Scope.HEALTH);
        int n = db.sql("""
                        update health_entry set current_version = current_version + 1
                        where id = ? and patient_id = ? and current_version = ? and (? or not confidential)""")
                .params(entryId, patientId, body.version(), a.seesConfidential()).update();
        if (n == 0) {
            throw ApiException.conflict("STALE", "This entry changed since you opened it.", "Refresh and try again.");
        }
        version(entryId, body.version() + 1, body.title(), body.details(), body.eventDate(), body.severity(),
                body.status(), a.userId(), body.reason());
        audit.success(a.userId(), "HEALTH_ENTRY_AMENDED", "HEALTH_ENTRY", entryId, a.subjectUserId(), null);
    }

    private void version(UUID id, int version, String title, String details, LocalDate date, String severity,
                         String status, UUID author, String reason) {
        db.sql("""
                        insert into health_entry_version(entry_id, version, title, details, event_date, severity, status,
                                                         author_user_id, change_reason) values (?,?,?,?,?,?,?,?,?)""")
                .params(id, version, title.trim(), details, date, severity, status, author, reason).update();
    }
}
