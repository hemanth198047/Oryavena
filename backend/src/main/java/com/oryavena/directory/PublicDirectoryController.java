package com.oryavena.directory;

import com.oryavena.common.ApiException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.*;

/**
 * Public discovery. Searches are POSTs so health terms and location never appear in URLs or access logs.
 * Ordering is by a single stated factor; there are no paid placements and no claim that one provider is better.
 */
@RestController
@RequestMapping("/api/v1/public")
public class PublicDirectoryController {
    record DoctorSearch(@Size(max = 80) String q, @Size(max = 40) String specialty, @Size(max = 80) String city,
                        @Pattern(regexp = "[a-z]{2}") String language,
                        @Pattern(regexp = "IN_PERSON|VIDEO|AUDIO|HOME_VISIT") String mode,
                        @Min(0) Integer maxFee, @DecimalMin("-90") @DecimalMax("90") Double lat,
                        @DecimalMin("-180") @DecimalMax("180") Double lng, @Min(1) @Max(500) Integer radiusKm,
                        @Pattern(regexp = "DISTANCE|FEE|NAME") String sort) {
    }
    record FacilitySearch(@Size(max = 80) String q, @Size(max = 80) String city,
                          @Pattern(regexp = "CLINIC|HOSPITAL|PHARMACY|LABORATORY|RADIOLOGY|THERAPY_CENTRE") String type,
                          boolean emergencyOnly, @Pattern(regexp = "[A-Z_]{3,30}") String accessibility,
                          @Size(max = 80) String insurer, @DecimalMin("-90") @DecimalMax("90") Double lat,
                          @DecimalMin("-180") @DecimalMax("180") Double lng, @Min(1) @Max(500) Integer radiusKm) {
    }

    private static final String DISTANCE = """
            6371 * 2 * asin(sqrt(power(sin(radians(f.lat - :lat) / 2), 2)
              + cos(radians(:lat)) * cos(radians(f.lat)) * power(sin(radians(f.lng - :lng) / 2), 2)))""";

    private final JdbcClient db;

    public PublicDirectoryController(JdbcClient db) {
        this.db = db;
    }

    @GetMapping("/specialties")
    List<Map<String, Object>> specialties() {
        return db.sql("""
                        select code, name, plain_text "plainText", keywords, practice_system "practiceSystem",
                               review_status "reviewStatus"
                        from specialty order by (code <> 'GENERAL_PRACTICE'), name""").query().listOfRows();
    }

    @PostMapping("/search/doctors")
    List<Map<String, Object>> doctors(@Valid @RequestBody DoctorSearch s) {
        Map<String, Object> params = new HashMap<>();
        boolean located = s.lat() != null && s.lng() != null;
        String distance = "null::float8";
        if (located) {
            params.put("lat", s.lat());
            params.put("lng", s.lng());
            distance = DISTANCE;
        }
        StringBuilder affiliation = new StringBuilder(" a.practitioner_id = p.id and a.status = 'ACTIVE'");
        boolean needsAffiliation = false;
        if (has(s.city())) {
            affiliation.append(" and lower(f.city) = lower(:city)");
            params.put("city", s.city().trim());
            needsAffiliation = true;
        }
        if (has(s.mode())) {
            affiliation.append(" and :mode = any(a.modes)");
            params.put("mode", s.mode());
            needsAffiliation = true;
        }
        if (s.maxFee() != null) {
            affiliation.append(" and a.fee_minor <= :fee");
            params.put("fee", s.maxFee() * 100L);
            needsAffiliation = true;
        }
        if (located && s.radiusKm() != null) {
            affiliation.append(" and ").append(DISTANCE).append(" <= :radius");
            params.put("radius", s.radiusKm());
            needsAffiliation = true;
        }
        StringBuilder where = new StringBuilder(" true");
        if (needsAffiliation) {
            where.append(" and best.facility_id is not null");
        }
        if (has(s.specialty())) {
            where.append(" and exists (select 1 from practitioner_specialty ps where ps.practitioner_id = p.id and ps.specialty_code = :specialty)");
            params.put("specialty", s.specialty());
        }
        if (has(s.language())) {
            where.append(" and :language = any(p.languages)");
            params.put("language", s.language());
        }
        if (has(s.q())) {
            where.append(" ").append("""
                     and (p.display_name ilike :q or exists (select 1 from practitioner_specialty ps
                          join specialty sp on sp.code = ps.specialty_code where ps.practitioner_id = p.id
                          and (sp.name ilike :q or sp.plain_text ilike :q or sp.keywords ilike :q))
                        or exists (select 1 from affiliation a2 join listed_facility f2 on f2.id = a2.facility_id
                          where a2.practitioner_id = p.id and a2.status = 'ACTIVE' and f2.name ilike :q))""");
            params.put("q", like(s.q()));
        }
        String sort = s.sort() != null ? s.sort() : located ? "DISTANCE" : "NAME";
        String order = switch (sort) {
            case "DISTANCE" -> "best.distance nulls last, p.display_name";
            case "FEE" -> "best.fee_minor nulls last, p.display_name";
            default -> "p.display_name";
        };
        // lateral: the matching practice location that is nearest (or cheapest when no location is given)
        String sql = """
                select p.id, p.display_name "name", p.qualifications, p.practising_since "practisingSince",
                       array_to_string(p.languages, ',') languages, p.verified_at "verifiedAt",
                       (select string_agg(sp.name, ', ' order by sp.name) from practitioner_specialty ps
                          join specialty sp on sp.code = ps.specialty_code where ps.practitioner_id = p.id) specialties,
                       best.facility_name "facilityName", best.city, best.fee_minor "feeMinor", best.modes,
                       best.distance "distanceKm"
                from listed_practitioner p
                left join lateral (
                    select f.id facility_id, f.name facility_name, f.city, a.fee_minor,
                           array_to_string(a.modes, ',') modes, %s distance
                    from affiliation a join listed_facility f on f.id = a.facility_id
                    where %s order by distance nulls last, a.fee_minor nulls last limit 1
                ) best on true
                where %s order by %s limit 50""".formatted(distance, affiliation, where, order);
        List<Map<String, Object>> rows = db.sql(sql).params(params).query().listOfRows();
        for (Map<String, Object> row : rows) {
            List<String> why = new ArrayList<>();
            why.add("Registration checked by Oryavena");
            if (has(s.specialty()) || has(s.q())) why.add("Matches your search");
            if (row.get("distanceKm") instanceof Number n) why.add("%.1f km away in a straight line".formatted(n.doubleValue()));
            if (has(s.language())) why.add("Speaks your chosen language");
            if (has(s.mode())) why.add("Offers the consultation type you chose");
            if (s.maxFee() != null) why.add("Fee is within your limit");
            row.put("why", why);
        }
        return rows;
    }

    @PostMapping("/search/facilities")
    List<Map<String, Object>> facilities(@Valid @RequestBody FacilitySearch s) {
        Map<String, Object> params = new HashMap<>();
        boolean located = s.lat() != null && s.lng() != null;
        StringBuilder where = new StringBuilder(" true");
        if (located) {
            params.put("lat", s.lat());
            params.put("lng", s.lng());
            if (s.radiusKm() != null) {
                where.append(" and ").append(DISTANCE).append(" <= :radius");
                params.put("radius", s.radiusKm());
            }
        }
        if (has(s.city())) {
            where.append(" and lower(f.city) = lower(:city)");
            params.put("city", s.city().trim());
        }
        if (has(s.type())) {
            where.append(" and f.type = :type");
            params.put("type", s.type());
        }
        if (s.emergencyOnly()) {
            where.append(" and f.has_emergency");
        }
        if (has(s.accessibility())) {
            where.append(" and :access = any(f.accessibility)");
            params.put("access", s.accessibility());
        }
        if (has(s.insurer())) {
            where.append(" and exists (select 1 from unnest(f.insurers) i where i ilike :insurer)");
            params.put("insurer", like(s.insurer()));
        }
        if (has(s.q())) {
            where.append(" ").append("""
                     and (f.name ilike :q or exists (select 1 from facility_service fs
                          where fs.facility_id = f.id and fs.removed_at is null and fs.name ilike :q))""");
            params.put("q", like(s.q()));
        }
        String sql = """
                select f.id, f.name, f.type, f.address, f.city, f.phone, f.lat, f.lng, f.has_emergency "hasEmergency",
                       f.emergency_confirmed_at "emergencyConfirmedAt",
                       array_to_string(f.accessibility, ',') accessibility, %s "distanceKm"
                from listed_facility f where %s order by %s limit 50"""
                .formatted(located ? DISTANCE : "null::float8", where, located ? "\"distanceKm\", f.name" : "f.name");
        return db.sql(sql).params(params).query().listOfRows();
    }

    @GetMapping("/doctors/{id}")
    Map<String, Object> doctor(@PathVariable UUID id) {
        Map<String, Object> out = new LinkedHashMap<>(db.sql("""
                        select id, display_name "name", practice_system "practiceSystem", qualifications, bio,
                               registration_council "registrationCouncil", registration_number "registrationNumber",
                               registration_valid_until "registrationValidUntil", practising_since "practisingSince",
                               array_to_string(languages, ',') languages, verified_at "verifiedAt"
                        from listed_practitioner where id = ?""").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Listed practitioner")));
        out.put("specialties", db.sql("""
                        select sp.code, sp.name, sp.plain_text "plainText" from practitioner_specialty ps
                        join specialty sp on sp.code = ps.specialty_code where ps.practitioner_id = ? order by sp.name""")
                .param(id).query().listOfRows());
        out.put("locations", db.sql("""
                        select f.id "facilityId", f.name, f.address, f.city, f.phone, f.lat, f.lng, a.fee_minor "feeMinor",
                               array_to_string(a.modes, ',') modes
                        from affiliation a join listed_facility f on f.id = a.facility_id
                        where a.practitioner_id = ? and a.status = 'ACTIVE' order by f.name""").param(id).query().listOfRows());
        return out;
    }

    @GetMapping("/facilities/{id}")
    Map<String, Object> facility(@PathVariable UUID id) {
        Map<String, Object> out = new LinkedHashMap<>(db.sql("""
                        select id, name, type, address, city, phone, lat, lng, opening_hours "openingHours",
                               has_emergency "hasEmergency", emergency_confirmed_at "emergencyConfirmedAt",
                               array_to_string(accessibility, ',') accessibility, array_to_string(insurers, ', ') insurers,
                               verified_at "verifiedAt", updated_at "updatedAt"
                        from listed_facility where id = ?""").param(id).query().listOfRows().stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Listed facility")));
        out.put("services", db.sql("""
                        select id, name, fee_minor "feeMinor", updated_at "updatedAt" from facility_service
                        where facility_id = ? and removed_at is null order by name""").param(id).query().listOfRows());
        out.put("doctors", db.sql("""
                        select p.id, p.display_name "name", a.fee_minor "feeMinor", array_to_string(a.modes, ',') modes
                        from affiliation a join listed_practitioner p on p.id = a.practitioner_id
                        where a.facility_id = ? and a.status = 'ACTIVE' order by p.display_name""").param(id).query().listOfRows());
        out.put("asOf", LocalDate.now().toString());
        return out;
    }

    private static boolean has(String s) {
        return s != null && !s.isBlank();
    }

    private static String like(String s) {
        return "%" + s.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }
}
