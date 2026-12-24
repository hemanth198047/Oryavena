package com.oryavena.directory;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.common.DocumentStorage;
import com.oryavena.scheduling.Appointments;
import com.oryavena.tenancy.AccessPolicy;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.*;

/** Platform review of credentials and listings. Every decision is recorded with a reason. */
@RestController
@RequestMapping("/api/v1/platform")
public class VerificationController {
    record Decision(@NotNull @Pattern(regexp = "VERIFIED|REJECTED|SUSPENDED") String decision,
                    @NotBlank @Size(max = 500) String reason, @Future LocalDate validUntil) {
    }
    record Resolution(@NotNull @Pattern(regexp = "RESOLVED|DISMISSED") String status,
                      @NotBlank @Size(max = 500) String resolution) {
    }

    private final JdbcClient db;
    private final AccessPolicy access;
    private final AuditService audit;
    private final DocumentStorage storage;

    private final Appointments appointments;

    public VerificationController(JdbcClient db, AccessPolicy access, AuditService audit, DocumentStorage storage,
                                  Appointments appointments) {
        this.appointments = appointments;
        this.db = db;
        this.access = access;
        this.audit = audit;
        this.storage = storage;
    }

    /** Waiting reviews, verified registrations expiring within 60 days or expired, and suspensions. */
    @GetMapping("/practitioners")
    List<Map<String, Object>> practitioners() {
        access.requirePlatformAdmin();
        return db.sql("""
                        select p.id, p.display_name "name", p.practice_system "practiceSystem", p.status,
                               p.registration_council "registrationCouncil", p.registration_number "registrationNumber",
                               p.registration_valid_until "validUntil", p.qualifications,
                               (select string_agg(sp.name, ', ') from practitioner_specialty ps
                                  join specialty sp on sp.code = ps.specialty_code where ps.practitioner_id = p.id) specialties
                        from practitioner p
                        where p.status in ('SUBMITTED','SUSPENDED')
                           or (p.status = 'VERIFIED' and p.registration_valid_until <= current_date + 60)
                        order by (p.status = 'SUBMITTED') desc, p.submitted_at limit 200""").query().listOfRows();
    }

    @GetMapping("/practitioners/{id}/documents")
    List<Map<String, Object>> documents(@PathVariable UUID id) {
        access.requirePlatformAdmin();
        return db.sql("""
                        select id, kind, mime, uploaded_at "uploadedAt" from credential_document
                        where practitioner_id = ? and removed_at is null order by uploaded_at""")
                .param(id).query().listOfRows();
    }

    private record Stored(UUID key, String mime) {
    }

    @GetMapping("/practitioners/{id}/documents/{documentId}")
    ResponseEntity<byte[]> document(@PathVariable UUID id, @PathVariable UUID documentId) {
        UUID me = access.requirePlatformAdmin().userId();
        Stored s = db.sql("select storage_key, mime from credential_document where id = ? and practitioner_id = ? and removed_at is null")
                .params(documentId, id).query((rs, i) -> new Stored(rs.getObject(1, UUID.class), rs.getString(2)))
                .optional().orElseThrow(() -> ApiException.notFound("Document"));
        audit.success(me, "CREDENTIAL_VIEWED", "CREDENTIAL_DOCUMENT", documentId, null, null);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(s.mime()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment").cacheControl(CacheControl.noStore())
                .body(storage.get(s.key()));
    }

    @PostMapping("/practitioners/{id}/decision")
    @Transactional
    void decidePractitioner(@PathVariable UUID id, @Valid @RequestBody Decision d) {
        UUID me = access.requirePlatformAdmin().userId();
        // Separation of duties: nobody verifies their own registration.
        int n = db.sql("""
                        update practitioner set status = :status, status_reason = :reason,
                          verified_at = case when :status = 'VERIFIED' then now() end,
                          registration_valid_until = case when :status = 'VERIFIED' then cast(:until as date)
                                                          else registration_valid_until end
                        where id = :id and user_id <> :me
                          and (status = 'SUBMITTED' or (:status in ('SUSPENDED','VERIFIED') and status in ('VERIFIED','SUSPENDED')))""")
                .param("status", d.decision()).param("reason", d.reason())
                .param("until", d.validUntil() == null ? null : d.validUntil().toString())
                .param("id", id).param("me", me).update();
        record("PRACTITIONER", id, d, me, n);
        if (d.decision().equals("SUSPENDED")) {
            appointments.cancelUpcoming("a.practitioner_id = ?", id, me, "The provider is unavailable");
        }
    }

    @GetMapping("/facilities")
    List<Map<String, Object>> facilities() {
        access.requirePlatformAdmin();
        return db.sql("""
                        select f.id, f.name, f.type, f.address, f.city, f.phone, f.status, o.name "organization"
                        from facility f join organization o on o.id = f.org_id
                        where f.status <> 'REJECTED' order by (f.status = 'SUBMITTED') desc, f.updated_at desc limit 200""")
                .query().listOfRows();
    }

    @PostMapping("/facilities/{id}/decision")
    @Transactional
    void decideFacility(@PathVariable UUID id, @Valid @RequestBody Decision d) {
        UUID me = access.requirePlatformAdmin().userId();
        int n = db.sql("""
                        update facility set status = :status, status_reason = :reason,
                          verified_at = case when :status = 'VERIFIED' then now() end
                        where id = :id and (status = 'SUBMITTED' or (:status in ('SUSPENDED','VERIFIED') and status in ('VERIFIED','SUSPENDED')))""")
                .param("status", d.decision()).param("reason", d.reason()).param("id", id).update();
        record("FACILITY", id, d, me, n);
        if (d.decision().equals("SUSPENDED")) {
            appointments.cancelUpcoming("a.facility_id = ?", id, me, "The facility is unavailable");
        }
    }

    @GetMapping("/listing-reports")
    List<Map<String, Object>> reports() {
        access.requirePlatformAdmin();
        return db.sql("""
                        select r.id, r.kind, r.reason, r.created_at "createdAt",
                               coalesce(p.display_name, f.name) "provider"
                        from listing_report r
                        left join practitioner p on r.kind = 'PRACTITIONER' and p.id = r.provider_id
                        left join facility f on r.kind = 'FACILITY' and f.id = r.provider_id
                        where r.status = 'OPEN' order by r.created_at limit 200""").query().listOfRows();
    }

    @PostMapping("/listing-reports/{id}")
    @Transactional
    void resolve(@PathVariable UUID id, @Valid @RequestBody Resolution r) {
        UUID me = access.requirePlatformAdmin().userId();
        if (db.sql("update listing_report set status = ?, resolution = ?, resolved_at = now() where id = ? and status = 'OPEN'")
                .params(r.status(), r.resolution(), id).update() == 1) {
            audit.success(me, "LISTING_REPORT_" + r.status(), "LISTING_REPORT", id, null, null);
        }
    }

    private void record(String type, UUID id, Decision d, UUID me, int updated) {
        if (updated == 0) {
            throw ApiException.conflict("NOT_ALLOWED", "This decision does not apply to the listing's current state.",
                    "Refresh the queue. You cannot verify your own profile.");
        }
        db.sql("insert into credential_review(subject_type, subject_id, decision, reason, reviewer_id) values (?,?,?,?,?)")
                .params(type, id, d.decision(), d.reason(), me).update();
        audit.success(me, type + "_" + d.decision(), type, id, null, null);
    }
}
