package com.oryavena.directory;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/v1")
public class SavedController {
    record Provider(@NotNull @Pattern(regexp = "PRACTITIONER|FACILITY") String kind, @NotNull UUID providerId) {
    }
    record Report(@NotNull @Pattern(regexp = "PRACTITIONER|FACILITY") String kind, @NotNull UUID providerId,
                  @NotBlank @Size(min = 10, max = 1000) String reason) {
    }

    private final JdbcClient db;
    private final AuditService audit;

    public SavedController(JdbcClient db, AuditService audit) {
        this.db = db;
        this.audit = audit;
    }

    @GetMapping("/me/saved-providers")
    List<Map<String, Object>> saved() {
        UUID me = CurrentUser.get().userId();
        return db.sql("""
                        select s.kind, s.provider_id id, coalesce(p.display_name, f.name) "name",
                               (p.id is not null or f.id is not null) "available"
                        from saved_provider s
                        left join listed_practitioner p on s.kind = 'PRACTITIONER' and p.id = s.provider_id
                        left join listed_facility f on s.kind = 'FACILITY' and f.id = s.provider_id
                        where s.user_id = ? order by s.saved_at desc""").param(me).query().listOfRows();
    }

    @PostMapping("/me/saved-providers")
    void save(@Valid @RequestBody Provider p) {
        requireListed(p.kind(), p.providerId());
        db.sql("insert into saved_provider(user_id, kind, provider_id) values (?,?,?) on conflict do nothing")
                .params(CurrentUser.get().userId(), p.kind(), p.providerId()).update();
    }

    @DeleteMapping("/me/saved-providers/{kind}/{id}")
    void remove(@PathVariable String kind, @PathVariable UUID id) {
        db.sql("delete from saved_provider where user_id = ? and kind = ? and provider_id = ?")
                .params(CurrentUser.get().userId(), kind, id).update();
    }

    @PostMapping("/listing-reports")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @Transactional
    void report(@Valid @RequestBody Report r) {
        requireListed(r.kind(), r.providerId());
        UUID me = CurrentUser.get().userId();
        if (db.sql("select count(*) from listing_report where reporter_id = ? and created_at > now() - interval '1 day'")
                .param(me).query(Integer.class).single() >= 10) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "REPORT_LIMIT", "You have reached today's report limit.",
                    "Try again tomorrow.");
        }
        UUID id = UUID.randomUUID();
        db.sql("insert into listing_report(id, kind, provider_id, reporter_id, reason) values (?,?,?,?,?)")
                .params(id, r.kind(), r.providerId(), me, r.reason().trim()).update();
        audit.success(me, "LISTING_REPORTED", "LISTING_REPORT", id, me, null);
    }

    private void requireListed(String kind, UUID id) {
        String view = kind.equals("PRACTITIONER") ? "listed_practitioner" : "listed_facility";
        if (db.sql("select count(*) from " + view + " where id = ?").param(id).query(Integer.class).single() == 0) {
            throw ApiException.notFound("Listing");
        }
    }
}
