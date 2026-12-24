package com.oryavena.patient;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.identity.Contacts;
import com.oryavena.security.Crypto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/v1/patients/{patientId}")
public class ContactInsuranceController {
    record Contact(@NotBlank @Size(max = 120) String name, @NotBlank @Size(max = 60) String relation,
                   @NotBlank String phone, @Min(1) @Max(9) int priority) {
    }
    record Policy(@NotBlank @Size(max = 160) String insurer, @NotBlank @Size(min = 4, max = 60) String policyNumber,
                  @Size(max = 160) String planName, @Size(max = 160) String tpa, LocalDate validFrom, LocalDate validTo) {
    }

    private final JdbcClient db;
    private final PatientAccess access;
    private final AuditService audit;
    private final Crypto crypto;

    public ContactInsuranceController(JdbcClient db, PatientAccess access, AuditService audit, Crypto crypto) {
        this.db = db;
        this.access = access;
        this.audit = audit;
        this.crypto = crypto;
    }

    @GetMapping("/emergency-contacts")
    List<Map<String, Object>> contacts(@PathVariable UUID patientId) {
        access.read(patientId, Scope.EMERGENCY);
        return db.sql("select id, name, relation, phone, priority from emergency_contact where patient_id = ? order by priority, name")
                .param(patientId).query().listOfRows();
    }

    @PostMapping("/emergency-contacts")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void addContact(@PathVariable UUID patientId, @Valid @RequestBody Contact c) {
        var a = access.write(patientId, Scope.EMERGENCY);
        String phone = Contacts.normalize(c.phone());
        if (phone.contains("@")) {
            throw ApiException.badRequest("CONTACT_INVALID", "Enter a phone number.");
        }
        UUID id = UUID.randomUUID();
        db.sql("insert into emergency_contact(id, patient_id, name, relation, phone, priority) values (?,?,?,?,?,?)")
                .params(id, patientId, c.name().trim(), c.relation().trim(), phone, c.priority()).update();
        audit.success(a.userId(), "EMERGENCY_CONTACT_ADDED", "EMERGENCY_CONTACT", id, a.subjectUserId(), null);
    }

    @DeleteMapping("/emergency-contacts/{id}")
    @Transactional
    void removeContact(@PathVariable UUID patientId, @PathVariable UUID id) {
        var a = access.write(patientId, Scope.EMERGENCY);
        if (db.sql("delete from emergency_contact where id = ? and patient_id = ?").params(id, patientId).update() == 1) {
            audit.success(a.userId(), "EMERGENCY_CONTACT_REMOVED", "EMERGENCY_CONTACT", id, a.subjectUserId(), null);
        }
    }

    /** Self-declared policy details; coverage is not verified with any insurer. */
    @GetMapping("/insurance")
    List<Map<String, Object>> insurance(@PathVariable UUID patientId) {
        access.read(patientId, Scope.INSURANCE);
        return db.sql("""
                        select id, insurer, policy_number_last4 "policyLast4", plan_name "planName", tpa,
                               valid_from "validFrom", valid_to "validTo"
                        from insurance_policy where patient_id = ? and removed_at is null order by valid_to desc nulls last""")
                .param(patientId).query().listOfRows();
    }

    @PostMapping("/insurance")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void addPolicy(@PathVariable UUID patientId, @Valid @RequestBody Policy p) {
        var a = access.write(patientId, Scope.INSURANCE);
        if (p.validFrom() != null && p.validTo() != null && p.validTo().isBefore(p.validFrom())) {
            throw ApiException.badRequest("DATES", "The end date is before the start date.");
        }
        String number = p.policyNumber().trim();
        UUID id = UUID.randomUUID();
        db.sql("""
                        insert into insurance_policy(id, patient_id, insurer, policy_number_enc, policy_number_last4,
                                                     plan_name, tpa, valid_from, valid_to) values (?,?,?,?,?,?,?,?,?)""")
                .params(id, patientId, p.insurer().trim(), crypto.encrypt(number.getBytes(StandardCharsets.UTF_8)),
                        number.substring(Math.max(0, number.length() - 4)), p.planName(), p.tpa(), p.validFrom(), p.validTo())
                .update();
        audit.success(a.userId(), "INSURANCE_ADDED", "INSURANCE_POLICY", id, a.subjectUserId(), null);
    }

    @DeleteMapping("/insurance/{id}")
    @Transactional
    void removePolicy(@PathVariable UUID patientId, @PathVariable UUID id) {
        var a = access.write(patientId, Scope.INSURANCE);
        if (db.sql("update insurance_policy set removed_at = now() where id = ? and patient_id = ? and removed_at is null")
                .params(id, patientId).update() == 1) {
            audit.success(a.userId(), "INSURANCE_REMOVED", "INSURANCE_POLICY", id, a.subjectUserId(), null);
        }
    }
}
