package com.oryavena.diagnostics;

import com.oryavena.common.ApiException;
import com.oryavena.common.DocumentStorage;
import org.springframework.http.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.*;

/** Report read models. Callers authorise first. */
@Component
public class Reports {
    private final JdbcClient db;
    private final DocumentStorage storage;

    public Reports(JdbcClient db, DocumentStorage storage) {
        this.db = db;
        this.storage = storage;
    }

    /** Items of an order. Unless {@code drafts}, only the latest released version is included. */
    public List<Map<String, Object>> items(UUID orderId, boolean drafts) {
        var items = db.sql("""
                        select i.id, t.id "testId", t.name, t.kind, t.specimen, t.preparation from lab_order_item i
                        join lab_test t on t.id = i.test_id where i.order_id = ? order by t.name""")
                .param(orderId).query().listOfRows();
        for (var item : items) {
            report((UUID) item.get("id"), drafts).ifPresent(r -> item.put("report", r));
            if (drafts || item.containsKey("report")) {
                item.put("attachments", db.sql("select id, mime from lab_attachment where item_id = ? order by uploaded_at")
                        .param(item.get("id")).query().listOfRows());
            }
        }
        return items;
    }

    public Optional<Map<String, Object>> report(UUID itemId, boolean drafts) {
        var report = db.sql("""
                        select r.version, r.status, r.narrative, r.conclusion, r.change_reason "changeReason", r.created_at "at",
                               e.display_name "enteredBy", s.display_name "releasedBy"
                        from lab_report r join app_user e on e.id = r.entered_by left join app_user s on s.id = r.released_by
                        where r.item_id = ? and (? or r.status = 'RELEASED') order by r.version desc limit 1""")
                .params(itemId, drafts).query().listOfRows().stream().findFirst();
        report.ifPresent(r -> r.put("values", db.sql("""
                        select name, unit, value, ref_low "refLow", ref_high "refHigh", flag from lab_value
                        where item_id = ? and version = ? order by position""")
                .params(itemId, r.get("version")).query().listOfRows()));
        return report;
    }

    ResponseEntity<byte[]> attachment(UUID orderId, UUID attachmentId) {
        var a = db.sql("""
                        select a.storage_key, a.mime from lab_attachment a join lab_order_item i on i.id = a.item_id
                        where a.id = ? and i.order_id = ?""").params(attachmentId, orderId).query().listOfRows().stream()
                .findFirst().orElseThrow(() -> ApiException.notFound("File"));
        return ResponseEntity.ok().contentType(MediaType.parseMediaType((String) a.get("mime")))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment").cacheControl(CacheControl.noStore())
                .body(storage.get((UUID) a.get("storage_key")));
    }
}
