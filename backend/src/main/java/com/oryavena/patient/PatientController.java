package com.oryavena.patient;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@RestController
@RequestMapping("/api/v1/patients")
public class PatientController {
    record Dependant(@NotBlank @Size(max = 120) String fullName, @NotNull @Past LocalDate dateOfBirth,
                     @NotNull @Pattern(regexp = "PARENT|LEGAL_GUARDIAN") String relation,
                     @AssertTrue(message = "must be confirmed") boolean attested) {
    }
    record Profile(@NotBlank @Size(max = 120) String fullName, @PastOrPresent LocalDate dateOfBirth,
                   @Pattern(regexp = "FEMALE|MALE|INTERSEX|UNDISCLOSED") String sex,
                   @Pattern(regexp = "(A|B|AB|O)[+-]") String bloodGroup) {
    }

    private final JdbcClient db;
    private final PatientAccess access;
    private final AuditService audit;

    public PatientController(JdbcClient db, PatientAccess access, AuditService audit) {
        this.db = db;
        this.access = access;
        this.audit = audit;
    }

    /** Everyone I may act for. My own profile is created on first use. */
    @GetMapping
    @Transactional
    List<Map<String, Object>> list() {
        UUID me = CurrentUser.get().userId();
        db.sql("""
                        insert into patient(id, owner_user_id, full_name, created_by)
                        select ?, id, display_name, id from app_user where id = ?
                        on conflict (owner_user_id) do nothing""")
                .params(UUID.randomUUID(), me).update();
        return db.sql("""
                        select p.id, p.full_name "fullName", 'SELF' relation, 'PROFILE,HEALTH,DOCUMENTS,INSURANCE,EMERGENCY,APPOINTMENTS' scopes, true "canWrite"
                        from patient p where p.owner_user_id = :me
                        union all
                        select p.id, p.full_name, 'GUARDIAN', 'PROFILE,HEALTH,DOCUMENTS,INSURANCE,EMERGENCY,APPOINTMENTS', true
                        from patient p join patient_guardian g on g.patient_id = p.id
                        where g.user_id = :me and g.ended_at is null and %1$s
                        union all
                        select p.id, p.full_name, 'DELEGATE', array_to_string(d.scopes, ','), d.can_write
                        from patient p join delegation d on d.patient_id = p.id
                        where d.grantee_user_id = :me and d.revoked_at is null and d.accepted_at is not null and d.expires_at > now()
                          and (d.grantor_user_id = p.owner_user_id or exists (select 1 from patient_guardian g
                               where g.patient_id = p.id and g.user_id = d.grantor_user_id and g.ended_at is null and %1$s))
                        """.formatted(PatientAccess.MINOR))
                .param("me", me).query().listOfRows();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, UUID> addDependant(@Valid @RequestBody Dependant body) {
        if (!body.dateOfBirth().isAfter(LocalDate.now(ZoneId.of("Asia/Kolkata")).minusYears(18))) {
            throw ApiException.badRequest("NOT_A_MINOR",
                    "Adults manage their own records. Ask them to create an account and share access with you.");
        }
        UUID me = CurrentUser.get().userId();
        UUID id = UUID.randomUUID();
        db.sql("insert into patient(id, full_name, date_of_birth, created_by) values (?,?,?,?)")
                .params(id, body.fullName().trim(), body.dateOfBirth(), me).update();
        db.sql("insert into patient_guardian(patient_id, user_id, relation) values (?,?,?)")
                .params(id, me, body.relation()).update();
        audit.success(me, "DEPENDANT_ADDED", "PATIENT", id, me, null);
        return Map.of("id", id);
    }

    @GetMapping("/{id}/profile")
    Map<String, Object> profile(@PathVariable UUID id) {
        access.read(id, Scope.PROFILE);
        return db.sql("""
                        select id, full_name "fullName", date_of_birth "dateOfBirth", sex, blood_group "bloodGroup"
                        from patient where id = ?""").param(id).query().singleRow();
    }

    @PutMapping("/{id}/profile")
    @Transactional
    void update(@PathVariable UUID id, @Valid @RequestBody Profile p) {
        var a = access.write(id, Scope.PROFILE);
        // A date of birth decides guardian authority, so only the patient themself may change one once set.
        int n = db.sql("""
                        update patient set full_name = :name,
                          date_of_birth = case when owner_user_id = :me or date_of_birth is null then :dob else date_of_birth end,
                          sex = :sex, blood_group = :blood, updated_at = now() where id = :id""")
                .param("name", p.fullName().trim()).param("me", a.userId()).param("dob", p.dateOfBirth())
                .param("sex", p.sex()).param("blood", p.bloodGroup()).param("id", id).update();
        if (n == 1) {
            audit.success(a.userId(), "PROFILE_UPDATED", "PATIENT", id, a.subjectUserId(), null);
        }
    }
}
