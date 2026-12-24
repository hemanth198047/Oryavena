package com.oryavena.directory;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.identity.Contacts;
import com.oryavena.scheduling.Appointments;
import com.oryavena.security.CurrentUser;
import com.oryavena.tenancy.AccessPolicy;
import com.oryavena.tenancy.Permission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/** An organization's public listings. Name, type or location changes need verification again. */
@RestController
@RequestMapping("/api/v1/organizations/{orgId}")
public class FacilityController {
    record Facility(@NotNull UUID branchId, @NotBlank @Size(max = 160) String name,
                    @NotNull @Pattern(regexp = "CLINIC|HOSPITAL|PHARMACY|LABORATORY|RADIOLOGY|THERAPY_CENTRE") String type,
                    @NotBlank @Size(max = 300) String address, @NotBlank @Size(max = 80) String city,
                    @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
                    @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng, @NotBlank String phone,
                    @Size(max = 200) String openingHours, boolean hasEmergency,
                    Set<@Pattern(regexp = "WHEELCHAIR|LIFT|ACCESSIBLE_TOILET|ACCESSIBLE_PARKING|SIGN_LANGUAGE") String> accessibility,
                    @Size(max = 30) Set<@Size(max = 80) @Pattern(regexp = "[^,]+") String> insurers) {
    }
    record Service(@NotBlank @Size(max = 160) String name, @Min(0) @Max(10_000_000) Integer fee) {
    }
    record Decision(@NotNull @Pattern(regexp = "ACTIVE|DECLINED|ENDED") String status) {
    }

    private final JdbcClient db;
    private final AccessPolicy access;
    private final AuditService audit;

    private final Appointments appointments;

    public FacilityController(JdbcClient db, AccessPolicy access, AuditService audit, Appointments appointments) {
        this.appointments = appointments;
        this.db = db;
        this.access = access;
        this.audit = audit;
    }

    @GetMapping("/facilities")
    List<Map<String, Object>> list(@PathVariable UUID orgId) {
        access.require(orgId, Permission.ORG_READ);
        return db.sql("""
                        select id, branch_id "branchId", name, type, address, city, lat, lng, phone, opening_hours "openingHours",
                               has_emergency "hasEmergency", array_to_string(accessibility, ',') accessibility,
                               array_to_string(insurers, ',') insurers, status, status_reason "statusReason"
                        from facility where org_id = ? order by name""").param(orgId).query().listOfRows();
    }

    private record Existing(UUID id, String status, String name, String type, String address, String city, double lat, double lng) {
    }

    @PutMapping("/facilities")
    @Transactional
    void save(@PathVariable UUID orgId, @Valid @RequestBody Facility f) {
        access.require(orgId, Permission.FACILITY_MANAGE);
        if (db.sql("select count(*) from branch where id = ? and org_id = ?").params(f.branchId(), orgId)
                .query(Integer.class).single() == 0) {
            throw ApiException.notFound("Branch");
        }
        String phone = Contacts.normalize(f.phone());
        var old = db.sql("select id, status, name, type, address, city, lat, lng from facility where branch_id = ? for update")
                .param(f.branchId())
                .query((rs, i) -> new Existing(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getDouble(7), rs.getDouble(8)))
                .optional();
        UUID id = old.map(Existing::id).orElseGet(UUID::randomUUID);
        boolean reverify = old.isPresent() && !old.get().status().equals("SUSPENDED") && (old.get().status().equals("REJECTED")
                || !old.get().name().equals(f.name().trim()) || !old.get().type().equals(f.type())
                || !old.get().address().equals(f.address().trim()) || !old.get().city().equals(f.city().trim())
                || old.get().lat() != f.lat() || old.get().lng() != f.lng());
        if (old.isEmpty()) {
            db.sql("insert into facility(id, org_id, branch_id, name, type, address, city, lat, lng, phone) values (?,?,?,?,?,?,?,?,?,?)")
                    .params(id, orgId, f.branchId(), f.name().trim(), f.type(), f.address().trim(), f.city().trim(), f.lat(),
                            f.lng(), phone).update();
        }
        db.sql("""
                        update facility set name = ?, type = ?, address = ?, city = ?, lat = ?, lng = ?, phone = ?,
                          opening_hours = ?, has_emergency = ?,
                          emergency_confirmed_at = case when ? then now() else null end,
                          accessibility = string_to_array(?, ','), insurers = string_to_array(?, ','), updated_at = now(),
                          status = case when ? then 'SUBMITTED' else status end where id = ?""")
                .params(f.name().trim(), f.type(), f.address().trim(), f.city().trim(), f.lat(), f.lng(), phone,
                        f.openingHours(), f.hasEmergency(), f.hasEmergency(), join(f.accessibility()), join(f.insurers()),
                        reverify, id).update();
        audit.success(CurrentUser.get().userId(), "FACILITY_SAVED", "FACILITY", id, null, orgId);
    }

    @GetMapping("/facilities/{facilityId}/services")
    List<Map<String, Object>> services(@PathVariable UUID orgId, @PathVariable UUID facilityId) {
        access.require(orgId, Permission.ORG_READ);
        return db.sql("""
                        select s.id, s.name, s.fee_minor "feeMinor" from facility_service s join facility f on f.id = s.facility_id
                        where f.id = ? and f.org_id = ? and s.removed_at is null order by s.name""")
                .params(facilityId, orgId).query().listOfRows();
    }

    @PostMapping("/facilities/{facilityId}/services")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    void addService(@PathVariable UUID orgId, @PathVariable UUID facilityId, @Valid @RequestBody Service body) {
        requireOwn(orgId, facilityId);
        UUID id = UUID.randomUUID();
        db.sql("insert into facility_service(id, facility_id, name, fee_minor) values (?,?,?,?)")
                .params(id, facilityId, body.name().trim(), body.fee() == null ? null : body.fee() * 100L).update();
        audit.success(CurrentUser.get().userId(), "SERVICE_ADDED", "FACILITY_SERVICE", id, null, orgId);
    }

    @DeleteMapping("/facilities/{facilityId}/services/{id}")
    @Transactional
    void removeService(@PathVariable UUID orgId, @PathVariable UUID facilityId, @PathVariable UUID id) {
        requireOwn(orgId, facilityId);
        if (db.sql("update facility_service set removed_at = now() where id = ? and facility_id = ? and removed_at is null")
                .params(id, facilityId).update() == 1) {
            audit.success(CurrentUser.get().userId(), "SERVICE_REMOVED", "FACILITY_SERVICE", id, null, orgId);
        }
    }

    @GetMapping("/affiliations")
    List<Map<String, Object>> affiliations(@PathVariable UUID orgId) {
        access.require(orgId, Permission.FACILITY_MANAGE);
        return db.sql("""
                        select a.id, p.display_name "doctor", p.status "doctorStatus", p.registration_number "registrationNumber",
                               f.name "facility", a.status, a.fee_minor "feeMinor", array_to_string(a.modes, ',') modes
                        from affiliation a join facility f on f.id = a.facility_id join practitioner p on p.id = a.practitioner_id
                        where f.org_id = ? and a.status in ('REQUESTED','ACTIVE') order by a.status desc, p.display_name""")
                .param(orgId).query().listOfRows();
    }

    @PostMapping("/affiliations/{id}")
    @Transactional
    void decide(@PathVariable UUID orgId, @PathVariable UUID id, @Valid @RequestBody Decision body) {
        access.require(orgId, Permission.FACILITY_MANAGE);
        String from = body.status().equals("ENDED") ? "ACTIVE" : "REQUESTED";
        int n = db.sql("""
                        update affiliation a set status = ?, decided_at = now() from facility f
                        where a.id = ? and f.id = a.facility_id and f.org_id = ? and a.status = ?""")
                .params(body.status(), id, orgId, from).update();
        if (n == 0) {
            throw ApiException.conflict("STALE", "This request has already been handled.", "Refresh the list.");
        }
        if (body.status().equals("ENDED")) {
            appointments.cancelUpcoming("af.id = ?", id, CurrentUser.get().userId(), "The doctor no longer practises here");
        }
        audit.success(CurrentUser.get().userId(), "AFFILIATION_" + body.status(), "AFFILIATION", id, null, orgId);
    }

    private void requireOwn(UUID orgId, UUID facilityId) {
        access.require(orgId, Permission.FACILITY_MANAGE);
        if (db.sql("select count(*) from facility where id = ? and org_id = ?").params(facilityId, orgId)
                .query(Integer.class).single() == 0) {
            throw ApiException.notFound("Facility");
        }
    }

    private static String join(Set<String> values) {
        return values == null ? "" : String.join(",", new TreeSet<>(values));
    }
}
