package com.oryavena.directory;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.common.DocumentStorage;
import com.oryavena.scheduling.Appointments;
import com.oryavena.security.Crypto;
import com.oryavena.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.*;

/** A professional's own profile. Changing anything that was verified sends it back for verification. */
@RestController
@RequestMapping("/api/v1/practitioner")
public class PractitionerController {
    record Profile(@NotBlank @Size(max = 120) String displayName,
                   @NotNull @Pattern(regexp = "ALLOPATHY|DENTISTRY|AYURVEDA|YOGA_NATUROPATHY|UNANI|SIDDHA|SOWA_RIGPA|HOMOEOPATHY|NURSING|ALLIED") String practiceSystem,
                   @NotBlank @Size(max = 160) String registrationCouncil, @NotBlank @Size(max = 60) String registrationNumber,
                   @NotBlank @Size(max = 300) String qualifications, @Min(1950) @Max(2100) Integer practisingSince,
                   @Size(max = 1500) String bio, @NotEmpty Set<@Pattern(regexp = "[a-z]{2}") String> languages,
                   @NotEmpty @Size(max = 5) Set<String> specialties, boolean listed) {
    }
    record Request(@NotNull UUID facilityId, @Min(0) @Max(1_000_000) Integer fee,
                   @NotEmpty Set<@Pattern(regexp = "IN_PERSON|VIDEO|AUDIO|HOME_VISIT") String> modes) {
    }

    private final JdbcClient db;
    private final AuditService audit;
    private final DocumentStorage storage;

    private final Appointments appointments;

    public PractitionerController(JdbcClient db, AuditService audit, DocumentStorage storage, Appointments appointments) {
        this.appointments = appointments;
        this.db = db;
        this.audit = audit;
        this.storage = storage;
    }

    /** Returns {"profile": null} until the caller creates one. */
    @GetMapping
    Map<String, Object> mine() {
        var profile = db.sql("""
                        select id, display_name "displayName", practice_system "practiceSystem",
                               registration_council "registrationCouncil", registration_number "registrationNumber",
                               registration_valid_until "registrationValidUntil", qualifications,
                               practising_since "practisingSince", bio, array_to_string(languages, ',') languages, listed,
                               status, status_reason "statusReason",
                               (select string_agg(specialty_code, ',') from practitioner_specialty ps where ps.practitioner_id = p.id) specialties
                        from practitioner p where user_id = ?""").param(CurrentUser.get().userId()).query().listOfRows();
        return Collections.singletonMap("profile", profile.isEmpty() ? null : profile.getFirst());
    }

    private record Existing(UUID id, String status, String fingerprint) {
    }

    @PutMapping
    @Transactional
    void save(@Valid @RequestBody Profile p) {
        if (p.practisingSince() != null && p.practisingSince() > java.time.Year.now().getValue()) {
            throw ApiException.badRequest("VALIDATION", "Practising since cannot be in the future.");
        }
        UUID me = CurrentUser.get().userId();
        String languages = String.join(",", new TreeSet<>(p.languages()));
        Set<String> specialties = new TreeSet<>(p.specialties());
        String fingerprint = String.join("|", p.displayName().trim(), p.practiceSystem(), p.registrationCouncil().trim(),
                p.registrationNumber().trim(), p.qualifications().trim(), String.join(",", specialties));
        var existing = db.sql("""
                        select id, status, concat_ws('|', display_name, practice_system, registration_council, registration_number,
                               qualifications, (select string_agg(specialty_code, ',' order by specialty_code collate "C")
                                                from practitioner_specialty ps where ps.practitioner_id = p.id))
                        from practitioner p where user_id = ? for update""")
                .param(me).query((rs, i) -> new Existing(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)))
                .optional();
        if (existing.isPresent() && existing.get().status().equals("SUSPENDED")) {
            throw ApiException.conflict("SUSPENDED", "This profile is suspended.", "Contact platform support to appeal.");
        }
        int known = db.sql("select count(*) from specialty where code = any(string_to_array(?, ','))")
                .param(String.join(",", specialties)).query(Integer.class).single();
        if (known != specialties.size()) {
            throw ApiException.badRequest("SPECIALTY", "Choose specialties from the list.");
        }
        UUID id = existing.map(Existing::id).orElseGet(UUID::randomUUID);
        boolean reverify = existing.isPresent() && !existing.get().fingerprint().equals(fingerprint);
        if (existing.isEmpty()) {
            db.sql("""
                            insert into practitioner(id, user_id, display_name, practice_system, registration_council,
                              registration_number, qualifications) values (?,?,?,?,?,?,?)""")
                    .params(id, me, p.displayName().trim(), p.practiceSystem(), p.registrationCouncil().trim(),
                            p.registrationNumber().trim(), p.qualifications().trim()).update();
        }
        db.sql("""
                        update practitioner set display_name = ?, practice_system = ?, registration_council = ?,
                          registration_number = ?, qualifications = ?, practising_since = ?, bio = ?,
                          languages = string_to_array(?, ','), listed = ?, updated_at = now(),
                          status = case when ? then 'DRAFT' else status end,
                          verified_at = case when ? then null else verified_at end where id = ?""")
                .params(p.displayName().trim(), p.practiceSystem(), p.registrationCouncil().trim(),
                        p.registrationNumber().trim(), p.qualifications().trim(), p.practisingSince(), p.bio(), languages,
                        p.listed(), reverify, reverify, id).update();
        db.sql("delete from practitioner_specialty where practitioner_id = ?").param(id).update();
        specialties.forEach(code -> db.sql("insert into practitioner_specialty values (?,?)").params(id, code).update());
        audit.success(me, "PRACTITIONER_PROFILE_SAVED", "PRACTITIONER", id, me, null);
    }

    @GetMapping("/documents")
    List<Map<String, Object>> documents() {
        return db.sql("""
                        select id, kind, mime, uploaded_at "uploadedAt" from credential_document
                        where practitioner_id = ? and removed_at is null order by uploaded_at""")
                .param(myId()).query().listOfRows();
    }

    @PostMapping("/documents")
    @ResponseStatus(HttpStatus.CREATED)
    void upload(@RequestParam MultipartFile file, @RequestParam String kind) throws IOException {
        UUID practitioner = myId();
        if (!Set.of("IDENTITY", "REGISTRATION", "QUALIFICATION").contains(kind)) {
            throw ApiException.badRequest("VALIDATION", "Choose what the document proves.");
        }
        byte[] data = file.getBytes();
        String mime = DocumentStorage.sniff(data);
        UUID key = UUID.randomUUID();
        UUID id = UUID.randomUUID();
        storage.put(key, data);
        try {
            db.sql("insert into credential_document(id, practitioner_id, kind, mime, sha256, storage_key) values (?,?,?,?,?,?)")
                    .params(id, practitioner, kind, mime, Crypto.sha256(data), key).update();
        } catch (RuntimeException e) {
            storage.delete(key);
            throw e;
        }
        UUID me = CurrentUser.get().userId();
        audit.success(me, "CREDENTIAL_UPLOADED", "CREDENTIAL_DOCUMENT", id, me, null);
    }

    @PostMapping("/submit")
    @Transactional
    void submit() {
        UUID id = myId();
        if (db.sql("""
                        select count(distinct kind) from credential_document
                        where practitioner_id = ? and removed_at is null and kind in ('IDENTITY','REGISTRATION')""")
                .param(id).query(Integer.class).single() < 2) {
            throw ApiException.badRequest("DOCUMENTS_MISSING", "Upload proof of identity and of registration first.");
        }
        if (db.sql("update practitioner set status = 'SUBMITTED', status_reason = null, submitted_at = now() where id = ? and status in ('DRAFT','REJECTED')")
                .param(id).update() == 0) {
            throw ApiException.conflict("NOT_SUBMITTABLE", "This profile is not waiting to be submitted.", "Refresh the page.");
        }
        UUID me = CurrentUser.get().userId();
        audit.success(me, "PRACTITIONER_SUBMITTED", "PRACTITIONER", id, me, null);
    }

    @GetMapping("/affiliations")
    List<Map<String, Object>> affiliations() {
        return db.sql("""
                        select a.id, f.name, f.city, a.status, a.fee_minor "feeMinor", array_to_string(a.modes, ',') modes
                        from affiliation a join facility f on f.id = a.facility_id
                        where a.practitioner_id = ? order by a.requested_at desc""").param(myId()).query().listOfRows();
    }

    @PostMapping("/affiliations")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void request(@Valid @RequestBody Request body) {
        UUID practitioner = myId();
        UUID org = db.sql("select org_id from listed_facility where id = ?").param(body.facilityId())
                .query(UUID.class).optional().orElseThrow(() -> ApiException.notFound("Listed facility"));
        UUID id = UUID.randomUUID();
        int n = db.sql("""
                        insert into affiliation(id, practitioner_id, facility_id, fee_minor, modes)
                        values (?,?,?,?, string_to_array(?, ',')) on conflict do nothing""")
                .params(id, practitioner, body.facilityId(), body.fee() == null ? null : body.fee() * 100L,
                        String.join(",", new TreeSet<>(body.modes()))).update();
        if (n == 0) {
            throw ApiException.conflict("ALREADY_REQUESTED", "You already have a request or link with this facility.",
                    "End it first to change the fee or consultation types.");
        }
        audit.success(CurrentUser.get().userId(), "AFFILIATION_REQUESTED", "AFFILIATION", id, null, org);
    }

    @PostMapping("/affiliations/{id}/end")
    @Transactional
    void end(@PathVariable UUID id) {
        if (db.sql("update affiliation set status = 'ENDED', decided_at = now() where id = ? and practitioner_id = ? and status in ('REQUESTED','ACTIVE')")
                .params(id, myId()).update() == 1) {
            UUID me = CurrentUser.get().userId();
            appointments.cancelUpcoming("af.id = ?", id, me, "The doctor no longer practises here");
            audit.success(me, "AFFILIATION_ENDED", "AFFILIATION", id, me, null);
        }
    }

    private UUID myId() {
        return db.sql("select id from practitioner where user_id = ?").param(CurrentUser.get().userId())
                .query(UUID.class).optional().orElseThrow(() -> ApiException.conflict("NO_PROFILE",
                        "Create your professional profile first.", "Fill in and save the profile form."));
    }
}
