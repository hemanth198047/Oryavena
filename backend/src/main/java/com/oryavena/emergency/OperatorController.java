package com.oryavena.emergency;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.security.CurrentUser;
import com.oryavena.tenancy.AccessPolicy;
import com.oryavena.tenancy.Permission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.sql.Date;
import java.time.LocalDate;
import java.util.*;

import static com.oryavena.tenancy.Permission.*;

/** Ambulance operators: fleet, offers, trips. Plus the platform's vehicle check and the receiving hospital. */
@RestController
@RequestMapping("/api/v1")
public class OperatorController {
    record Vehicle(@NotBlank @Size(max = 20) String registration,
                   @NotNull @Pattern(regexp = "PATIENT_TRANSPORT|BASIC|ADVANCED|NEONATAL") String type,
                   @NotNull @DecimalMin("-90") @DecimalMax("90") Double baseLat, @NotNull @DecimalMin("-180") @DecimalMax("180") Double baseLng,
                   @NotBlank @Pattern(regexp = "\\+?[0-9 -]{8,16}") String phone, @NotNull LocalDate documentsValidUntil,
                   @NotBlank @Size(max = 500) String crewLicences) {
    }
    record Decision(@NotNull @Pattern(regexp = "VERIFIED|SUSPENDED") String decision, @NotBlank @Size(max = 300) String reason) {
    }
    record Member(@NotNull UUID userId) {
    }
    record Available(boolean available) {
    }
    record Accept(@NotNull UUID vehicleId, @Min(1) @Max(240) int etaMinutes) {
    }
    record Step(@NotNull @Pattern(regexp = "EN_ROUTE|ARRIVED|TRANSPORTING|COMPLETED") String status, UUID destinationId,
                @Min(0) @Max(10_000_000) Long charge, @Size(max = 1000) String note) {
    }
    record Point(@NotNull @DecimalMin("-90") @DecimalMax("90") Double lat, @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {
    }
    record Text(@NotBlank @Size(max = 1000) String text) {
    }

    private final JdbcClient db;
    private final AccessPolicy policy;
    private final Dispatch dispatch;
    private final AuditService audit;

    public OperatorController(JdbcClient db, AccessPolicy policy, Dispatch dispatch, AuditService audit) {
        this.db = db;
        this.policy = policy;
        this.dispatch = dispatch;
        this.audit = audit;
    }

    private UUID require(UUID orgId, Permission permission) {
        if (db.sql("select count(*) from organization where id = ? and type = 'AMBULANCE' and status = 'ACTIVE'").param(orgId)
                .query(Integer.class).single() == 0) {
            throw ApiException.forbidden();
        }
        policy.require(orgId, permission);
        return CurrentUser.get().userId();
    }

    @GetMapping("/dispatch/operators")
    List<Map<String, Object>> operators() {
        return db.sql("""
                        select o.id, o.name, bool_or(m.role in ('ORG_ADMIN','BRANCH_ADMIN','AMBULANCE_DISPATCHER')) "dispatcher",
                               bool_or(m.role in ('ORG_ADMIN','BRANCH_ADMIN')) "fleet", bool_or(m.role = 'AMBULANCE_CREW') "crew"
                        from organization o join membership m on m.org_id = o.id
                        where o.type = 'AMBULANCE' and o.status = 'ACTIVE' and m.user_id = ? and m.status = 'ACTIVE'
                          and m.role in ('ORG_ADMIN','BRANCH_ADMIN','AMBULANCE_DISPATCHER','AMBULANCE_CREW')
                        group by o.id, o.name order by o.name""").param(CurrentUser.get().userId()).query().listOfRows();
    }

    // ---- fleet

    @GetMapping("/dispatch/{org}/vehicles")
    List<Map<String, Object>> vehicles(@PathVariable UUID org) {
        require(org, DISPATCH);
        var list = db.sql("""
                        select id, registration, type, status, status_reason "reason", available, documents_valid_until "documentsValidUntil"
                        from ambulance_vehicle where org_id = ? order by registration""").param(org).query().listOfRows();
        list.forEach(v -> v.put("crew", db.sql("""
                        select u.display_name from vehicle_crew c join app_user u on u.id = c.user_id where c.vehicle_id = ?""")
                .param(v.get("id")).query(String.class).list()));
        return list;
    }

    @PostMapping("/dispatch/{org}/vehicles")
    @ResponseStatus(HttpStatus.CREATED)
    void addVehicle(@PathVariable UUID org, @Valid @RequestBody Vehicle v) {
        require(org, FLEET);
        if (db.sql("""
                        insert into ambulance_vehicle(id, org_id, registration, type, base_lat, base_lng, phone, documents_valid_until, crew_licences)
                        values (?,?,?,?,?,?,?,?,?) on conflict do nothing""")
                .params(UUID.randomUUID(), org, v.registration().replaceAll("\\s", "").toUpperCase(Locale.ROOT), v.type(), v.baseLat(),
                        v.baseLng(), v.phone(), Date.valueOf(v.documentsValidUntil()), v.crewLicences().trim()).update() == 0) {
            throw ApiException.conflict("DUPLICATE", "That vehicle is already registered.", "Contact support if it is yours.");
        }
    }

    @GetMapping("/dispatch/{org}/crew")
    List<Map<String, Object>> crew(@PathVariable UUID org) {
        require(org, DISPATCH);
        return db.sql("""
                        select u.id "userId", u.display_name "name" from membership m join app_user u on u.id = m.user_id
                        where m.org_id = ? and m.role = 'AMBULANCE_CREW' and m.status = 'ACTIVE' order by 2""")
                .param(org).query().listOfRows();
    }

    /** A new crew member means the platform checks the vehicle again. */
    @PostMapping("/dispatch/{org}/vehicles/{id}/crew")
    @Transactional
    void addCrew(@PathVariable UUID org, @PathVariable UUID id, @Valid @RequestBody Member m) {
        require(org, FLEET);
        if (crew(org).stream().noneMatch(c -> c.get("userId").equals(m.userId()))
                || db.sql("select count(*) from ambulance_vehicle where id = ? and org_id = ?").params(id, org).query(Integer.class).single() == 0) {
            throw ApiException.notFound("Vehicle or crew member");
        }
        if (db.sql("insert into vehicle_crew(vehicle_id, user_id) values (?,?) on conflict do nothing").params(id, m.userId()).update() == 1) {
            db.sql("update ambulance_vehicle set status = 'PENDING', available = false where id = ?").param(id).update();
        }
    }

    @PutMapping("/dispatch/{org}/vehicles/{id}/availability")
    @Transactional
    void availability(@PathVariable UUID org, @PathVariable UUID id, @RequestBody Available body) {
        require(org, DISPATCH);
        if (db.sql("""
                        update ambulance_vehicle v set available = ? where id = ? and org_id = ? and (not ? or status = 'VERIFIED')
                          and not exists (select 1 from ambulance_request r where r.vehicle_id = v.id and r.status in %s)"""
                        .formatted(Dispatch.ACTIVE))
                .params(body.available(), id, org, body.available()).update() == 0) {
            throw ApiException.conflict("NOT_ALLOWED_NOW", "The vehicle is unchecked or on a trip.", "Finish the trip or wait for the check.");
        }
    }

    // ---- platform check

    @GetMapping("/platform/ambulances")
    List<Map<String, Object>> review() {
        policy.requirePlatformAdmin();
        return db.sql("""
                        select v.id, v.registration, v.type, v.status, v.documents_valid_until "documentsValidUntil",
                               v.crew_licences "crewLicences", o.name "operator",
                               (select string_agg(u.display_name, ', ') from vehicle_crew c join app_user u on u.id = c.user_id
                                  where c.vehicle_id = v.id) "crew"
                        from ambulance_vehicle v join organization o on o.id = v.org_id
                        order by (v.status <> 'PENDING'), v.documents_valid_until limit 200""").query().listOfRows();
    }

    @PostMapping("/platform/ambulances/{id}/decision")
    void decide(@PathVariable UUID id, @Valid @RequestBody Decision d) {
        policy.requirePlatformAdmin();
        if (db.sql("""
                        update ambulance_vehicle set status = ?, status_reason = ?, available = false
                        where id = ?""").params(d.decision(), d.reason(), id).update() == 0) {
            throw ApiException.notFound("Vehicle");
        }
        audit.success(CurrentUser.get().userId(), "AMBULANCE_" + d.decision(), "VEHICLE", id, null, null);
    }

    // ---- offers and trips

    /** Before accepting, only roughly where and what is needed: no phone number or name. */
    @GetMapping("/dispatch/{org}/offers")
    List<Map<String, Object>> offers(@PathVariable UUID org) {
        require(org, DISPATCH);
        var list = db.sql("""
                        select r.id, r.type_needed "type", r.landmark, r.note, round(r.lat::numeric, 2) "lat", round(r.lng::numeric, 2) "lng", r.created_at "createdAt", f.expires_at "expiresAt",
                          exists (select 1 from ambulance_request x where x.phone_hash = r.phone_hash and x.id <> r.id
                                  and x.status in %s) "possibleDuplicate"
                        from dispatch_offer f join ambulance_request r on r.id = f.request_id
                        where f.org_id = ? and f.status = 'OFFERED' and f.expires_at > now() and r.status = 'REQUESTED'
                        order by r.created_at""".formatted(Dispatch.ACTIVE)).param(org).query().listOfRows();
        list.forEach(o -> {
            o.put("landmark", dispatch.open((byte[]) o.get("landmark")));
            o.put("note", dispatch.open((byte[]) o.get("note")));
        });
        return list;
    }

    @PostMapping("/dispatch/{org}/offers/{requestId}/accept")
    @Transactional
    void accept(@PathVariable UUID org, @PathVariable UUID requestId, @Valid @RequestBody Accept body) {
        UUID me = require(org, DISPATCH);
        String type = db.sql("""
                        select r.type_needed from ambulance_request r join dispatch_offer f on f.request_id = r.id
                        where r.id = ? and f.org_id = ? and f.status = 'OFFERED' and f.expires_at > now() and r.status = 'REQUESTED'
                        for update of r""").params(requestId, org).query(String.class).optional()
                .orElseThrow(() -> ApiException.conflict("GONE", "This request is no longer open to you.", "Refresh."));
        if (db.sql("""
                        update ambulance_vehicle v set available = false where v.id = :id and v.org_id = :org and v.status = 'VERIFIED'
                          and v.available and v.documents_valid_until >= (now() at time zone 'Asia/Kolkata')::date and %s"""
                        .formatted(Dispatch.SUITS))
                .param("id", body.vehicleId()).param("org", org).param("type", type).update() == 0) {
            throw ApiException.conflict("VEHICLE", "That vehicle is not free or not suitable.", "Choose another.");
        }
        db.sql("update ambulance_request set status = 'ACCEPTED', org_id = ?, vehicle_id = ?, eta_minutes = ? where id = ?")
                .params(org, body.vehicleId(), body.etaMinutes(), requestId).update();
        db.sql("update dispatch_offer set status = case when org_id = ? then 'ACCEPTED' else 'EXPIRED' end where request_id = ? and status = 'OFFERED'")
                .params(org, requestId).update();
        dispatch.event(requestId, me, "ACCEPTED", null);
        db.sql("select user_id from vehicle_crew where vehicle_id = ?").param(body.vehicleId()).query(UUID.class).list()
                .forEach(u -> audit.success(me, "CREW_ASSIGNED", "USER", u, null, null));
        dispatch.tellStaff(org, List.of("AMBULANCE_CREW"), "A trip was accepted. Check your dispatch screen", "/dispatch");
        dispatch.tellRequester(requestId, "An ambulance operator accepted your request");
    }

    @PostMapping("/dispatch/{org}/offers/{requestId}/decline")
    @Transactional
    void decline(@PathVariable UUID org, @PathVariable UUID requestId) {
        require(org, DISPATCH);
        db.sql("select id from ambulance_request where id = ? for update").param(requestId).query(UUID.class).optional();
        if (db.sql("update dispatch_offer set status = 'DECLINED' where request_id = ? and org_id = ? and status = 'OFFERED'")
                .params(requestId, org).update() == 1
                && db.sql("select count(*) from ambulance_request where id = ? and status = 'REQUESTED'").param(requestId)
                .query(Integer.class).single() == 1) {
            dispatch.offer(requestId);
        }
    }

    /** Dispatchers see the operator's trips; crew see only the vehicle they are on. */
    private boolean dispatcher(UUID org) {
        return db.sql("""
                        select count(*) from membership where org_id = ? and user_id = ? and status = 'ACTIVE'
                          and role in ('ORG_ADMIN','BRANCH_ADMIN','AMBULANCE_DISPATCHER')""")
                .params(org, CurrentUser.get().userId()).query(Integer.class).single() > 0;
    }

    @GetMapping("/dispatch/{org}/trips")
    List<Map<String, Object>> trips(@PathVariable UUID org) {
        boolean all = dispatcher(org);
        UUID me = require(org, all ? DISPATCH : AMBULANCE_CREW_WORK);
        var list = db.sql("""
                        select r.id, r.status, r.type_needed "type", r.lat, r.lng, r.phone, r.landmark, r.note, r.created_at "createdAt",
                               r.charge_minor "chargeMinor", r.share_profile "shareProfile", r.patient_id "patientId",
                               v.registration, f.name "destination", r.received_at "receivedAt"
                        from ambulance_request r join ambulance_vehicle v on v.id = r.vehicle_id
                        left join facility f on f.id = r.destination_id
                        where r.org_id = ? and (? or exists (select 1 from vehicle_crew c where c.vehicle_id = r.vehicle_id and c.user_id = ?))
                        order by (r.status not in %s), r.created_at desc limit 50""".formatted(Dispatch.ACTIVE))
                .params(org, all, me).query().listOfRows();
        list.forEach(t -> {
            boolean active = !List.of("COMPLETED", "CANCELLED", "UNFULFILLED").contains((String) t.get("status"));
            // Address, phone and health details are for the trip; history keeps only what billing needs.
            for (String k : List.of("phone", "landmark", "note")) {
                t.put(k, active ? dispatch.open((byte[]) t.get(k)) : null);
            }
            if (!active) {
                t.put("lat", null);
                t.put("lng", null);
            }
            if (active && (boolean) t.remove("shareProfile")) {
                t.put("profile", profile((UUID) t.get("patientId")));
                audit.success(me, "EMERGENCY_PROFILE_VIEWED", "PATIENT", (UUID) t.get("patientId"), null, org);
            }
            t.remove("patientId");
            t.put("notes", db.sql("select at, note from trip_event where request_id = ? and event = 'NOTE' order by id")
                    .param(t.get("id")).query().listOfRows());
        });
        return list;
    }

    private Map<String, Object> profile(UUID patientId) {
        var p = new LinkedHashMap<>(db.sql("""
                        select full_name "fullName", date_of_birth "dateOfBirth", blood_group "bloodGroup" from patient where id = ?""")
                .param(patientId).query().singleRow());
        p.put("entries", db.sql("""
                        select e.type, v.title from health_entry e join health_entry_version v on v.entry_id = e.id and v.version = e.current_version
                        where e.patient_id = ? and not e.confidential and v.status = 'ACTIVE'
                          and e.type in ('ALLERGY','ADVERSE_REACTION','CONDITION','MEDICATION') order by e.type""")
                .param(patientId).query().listOfRows());
        p.put("contacts", db.sql("select name, relation, phone from emergency_contact where patient_id = ? order by priority")
                .param(patientId).query().listOfRows());
        return p;
    }

    private record Trip(UUID org, UUID vehicle, String status) {
    }

    private Trip trip(UUID requestId, UUID me) {
        Trip t = db.sql("select org_id, vehicle_id, status from ambulance_request where id = ? and vehicle_id is not null for update")
                .param(requestId).query((rs, i) -> new Trip(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getString(3)))
                .optional().orElseThrow(ApiException::forbidden);
        boolean all = dispatcher(t.org());
        require(t.org(), all ? DISPATCH : AMBULANCE_CREW_WORK);
        if (!all && db.sql("select count(*) from vehicle_crew where vehicle_id = ? and user_id = ?").params(t.vehicle(), me)
                .query(Integer.class).single() == 0) {
            throw ApiException.forbidden();
        }
        return t;
    }

    private static final Map<String, List<String>> NEXT = Map.of("ACCEPTED", List.of("EN_ROUTE"), "EN_ROUTE", List.of("ARRIVED"),
            "ARRIVED", List.of("TRANSPORTING", "COMPLETED"), "TRANSPORTING", List.of("COMPLETED"));

    @PostMapping("/trips/{id}/status")
    @Transactional
    void step(@PathVariable UUID id, @Valid @RequestBody Step s) {
        UUID me = CurrentUser.get().userId();
        Trip t = trip(id, me);
        if (!NEXT.getOrDefault(t.status(), List.of()).contains(s.status())) {
            throw ApiException.conflict("NOT_ALLOWED_NOW", "That step does not come next.", "Refresh.");
        }
        if (s.status().equals("TRANSPORTING")) {
            if (s.destinationId() == null || db.sql("select count(*) from listed_facility where id = ? and has_emergency")
                    .param(s.destinationId()).query(Integer.class).single() == 0) {
                throw ApiException.badRequest("DESTINATION", "Choose the emergency department you are going to.");
            }
            db.sql("update ambulance_request set destination_id = ? where id = ?").params(s.destinationId(), id).update();
            db.sql("""
                            select m.user_id from membership m join facility f on f.org_id = m.org_id
                            where f.id = ? and m.status = 'ACTIVE' and m.role in ('RECEPTIONIST','NURSE')
                              and (m.branch_id is null or m.branch_id = f.branch_id)""").param(s.destinationId()).query(UUID.class).list()
                    .forEach(u -> dispatch.tellUser(u, "An ambulance is on its way to your emergency department", "/hospital"));
        }
        if (s.status().equals("COMPLETED")) {
            if (t.status().equals("ARRIVED") && (s.note() == null || s.note().isBlank())) {
                throw ApiException.badRequest("NOTE_REQUIRED", "Say why the patient was not transported.");
            }
            db.sql("update ambulance_request set completed_at = now(), charge_minor = ? where id = ?").params(s.charge(), id).update();
            db.sql("update ambulance_vehicle set available = true, lat = null, lng = null, location_at = null where id = ? and status = 'VERIFIED'")
                    .param(t.vehicle()).update();
        }
        db.sql("update ambulance_request set status = ? where id = ?").params(s.status(), id).update();
        dispatch.event(id, me, s.status(), null);
        if (s.note() != null && !s.note().isBlank()) {
            dispatch.event(id, me, "NOTE", s.note().trim());
        }
        dispatch.tellRequester(id, "Ambulance update: " + s.status().toLowerCase(Locale.ROOT).replace('_', ' '));
    }

    @PostMapping("/trips/{id}/location")
    @Transactional
    void location(@PathVariable UUID id, @Valid @RequestBody Point p) {
        Trip t = trip(id, CurrentUser.get().userId());
        if (!NEXT.containsKey(t.status())) {
            throw ApiException.conflict("TRIP_OVER", "Location is only shared during a trip.", "Stop sharing.");
        }
        db.sql("update ambulance_vehicle set lat = ?, lng = ?, location_at = now() where id = ?").params(p.lat(), p.lng(), t.vehicle()).update();
    }

    /** Handover notes are appended, never edited. */
    @PostMapping("/trips/{id}/notes")
    @Transactional
    void note(@PathVariable UUID id, @Valid @RequestBody Text body) {
        UUID me = CurrentUser.get().userId();
        trip(id, me);
        dispatch.event(id, me, "NOTE", body.text().trim());
    }

    /** The vehicle cannot do it (breakdown, crew): the request goes back out to others. */
    @PostMapping("/trips/{id}/release")
    @Transactional
    void release(@PathVariable UUID id, @Valid @RequestBody Text why) {
        UUID me = CurrentUser.get().userId();
        Trip t = trip(id, me);
        if (!List.of("ACCEPTED", "EN_ROUTE").contains(t.status())) {
            throw ApiException.conflict("NOT_ALLOWED_NOW", "The crew has already reached the patient.", "Speak to your dispatcher.");
        }
        db.sql("update ambulance_request set status = 'REQUESTED', org_id = null, vehicle_id = null, eta_minutes = null where id = ?").param(id).update();
        db.sql("update dispatch_offer set status = 'DECLINED' where request_id = ? and org_id = ?").params(id, t.org()).update();
        db.sql("update ambulance_vehicle set lat = null, lng = null, location_at = null where id = ?").param(t.vehicle()).update();
        dispatch.event(id, me, "RELEASED", why.text().trim());
        dispatch.tellRequester(id, "Your ambulance could not come. We are asking others. Call 108 if urgent");
        dispatch.offer(id);
    }

    // ---- receiving hospital

    private UUID hospital(UUID fid) {
        var f = db.sql("select org_id, branch_id from listed_facility where id = ?").param(fid).query().listOfRows().stream()
                .findFirst().orElseThrow(ApiException::forbidden);
        if (policy.require((UUID) f.get("org_id"), HOSPITAL_DESK).stream()
                .noneMatch(g -> g.branchId() == null || g.branchId().equals(f.get("branch_id")))) {
            throw ApiException.forbidden();
        }
        return CurrentUser.get().userId();
    }

    @GetMapping("/hospital/{fid}/incoming")
    List<Map<String, Object>> incoming(@PathVariable UUID fid) {
        UUID me = hospital(fid);
        var list = db.sql("""
                        select r.id, r.status, r.type_needed "type", r.note, v.registration, v.phone "vehiclePhone", r.received_at "receivedAt"
                        from ambulance_request r join ambulance_vehicle v on v.id = r.vehicle_id
                        where r.destination_id = ? and (r.status = 'TRANSPORTING'
                              or (r.status = 'COMPLETED' and r.completed_at > now() - interval '12 hours'))
                        order by r.received_at nulls first, r.created_at""").param(fid).query().listOfRows();
        list.forEach(r -> {
            r.put("note", dispatch.open((byte[]) r.get("note")));
            r.put("notes", db.sql("select at, note from trip_event where request_id = ? and event = 'NOTE' order by id")
                    .param(r.get("id")).query().listOfRows());
        });
        audit.success(me, "INCOMING_VIEWED", "FACILITY", fid, null, null);
        return list;
    }

    @PostMapping("/hospital/{fid}/incoming/{id}/received")
    void received(@PathVariable UUID fid, @PathVariable UUID id) {
        UUID me = hospital(fid);
        if (db.sql("update ambulance_request set received_by = ?, received_at = now() where id = ? and destination_id = ? and received_at is null")
                .params(me, id, fid).update() == 0) {
            throw ApiException.conflict("ALREADY_DONE", "Already acknowledged.", "Refresh.");
        }
        audit.success(me, "HANDOVER_RECEIVED", "AMBULANCE_REQUEST", id, null, null);
    }
}
