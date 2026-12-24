package com.oryavena.patient;

import com.oryavena.audit.AuditService;
import com.oryavena.common.ApiException;
import com.oryavena.security.Crypto;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/v1/patients/{patientId}/documents")
public class DocumentController {
    private static final Set<String> CATEGORIES =
            Set.of("REPORT", "PRESCRIPTION", "DISCHARGE_SUMMARY", "INSURANCE", "IMAGE", "OTHER");

    private final JdbcClient db;
    private final PatientAccess access;
    private final AuditService audit;
    private final DocumentStorage storage;

    public DocumentController(JdbcClient db, PatientAccess access, AuditService audit, DocumentStorage storage) {
        this.db = db;
        this.access = access;
        this.audit = audit;
        this.storage = storage;
    }

    @GetMapping
    List<Map<String, Object>> list(@PathVariable UUID patientId) {
        var a = access.read(patientId, Scope.DOCUMENTS);
        return db.sql("""
                        select id, category, title, mime, size_bytes "size", confidential, scan_status "scanStatus",
                               document_date "documentDate", created_at "createdAt"
                        from document where patient_id = ? and removed_at is null and (? or not confidential)
                        order by created_at desc""")
                .params(patientId, a.seesConfidential()).query().listOfRows();
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, UUID> upload(@PathVariable UUID patientId, @RequestParam MultipartFile file, @RequestParam String title,
                             @RequestParam String category, @RequestParam(defaultValue = "false") boolean confidential,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate documentDate)
            throws IOException {
        var a = access.write(patientId, Scope.DOCUMENTS);
        if (confidential && !a.seesConfidential()) {
            throw ApiException.forbidden();
        }
        if (!CATEGORIES.contains(category) || title.isBlank() || title.length() > 200) {
            throw ApiException.badRequest("VALIDATION", "Enter a title and choose a category.");
        }
        byte[] data = file.getBytes();
        String mime = sniff(data);
        UUID id = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        storage.put(key, data);
        try {
            db.sql("""
                            insert into document(id, patient_id, category, title, mime, size_bytes, sha256, storage_key,
                                                 confidential, document_date, uploaded_by) values (?,?,?,?,?,?,?,?,?,?,?)""")
                    .params(id, patientId, category, title.trim(), mime, data.length, Crypto.sha256(data), key,
                            confidential, documentDate, a.userId()).update();
        } catch (RuntimeException e) {
            storage.delete(key);
            throw e;
        }
        audit.success(a.userId(), "DOCUMENT_UPLOADED", "DOCUMENT", id, a.subjectUserId(), null);
        return Map.of("id", id);
    }

    private record Stored(UUID key, String mime) {
    }

    @GetMapping("/{id}/content")
    ResponseEntity<byte[]> content(@PathVariable UUID patientId, @PathVariable UUID id) {
        var a = access.read(patientId, Scope.DOCUMENTS);
        Stored s = db.sql("""
                        select storage_key, mime from document
                        where id = ? and patient_id = ? and removed_at is null and (? or not confidential)""")
                .params(id, patientId, a.seesConfidential())
                .query((rs, i) -> new Stored(rs.getObject(1, UUID.class), rs.getString(2)))
                .optional().orElseThrow(() -> ApiException.notFound("Document"));
        audit.success(a.userId(), "DOCUMENT_DOWNLOADED", "DOCUMENT", id, a.subjectUserId(), null);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(s.mime()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment")
                .cacheControl(CacheControl.noStore())
                .body(storage.get(s.key()));
    }

    /** Hidden from use but retained, pending an approved retention and erasure policy. */
    @DeleteMapping("/{id}")
    void remove(@PathVariable UUID patientId, @PathVariable UUID id) {
        var a = access.write(patientId, Scope.DOCUMENTS);
        if (db.sql("update document set removed_at = now() where id = ? and patient_id = ? and removed_at is null and (? or not confidential)")
                .params(id, patientId, a.seesConfidential()).update() == 1) {
            audit.success(a.userId(), "DOCUMENT_REMOVED", "DOCUMENT", id, a.subjectUserId(), null);
        }
    }

    /** Type is decided by content, never by the client's file name or header. */
    private static String sniff(byte[] d) {
        if (starts(d, 0x25, 0x50, 0x44, 0x46, 0x2D)) return "application/pdf";
        if (starts(d, 0x89, 0x50, 0x4E, 0x47)) return "image/png";
        if (starts(d, 0xFF, 0xD8, 0xFF)) return "image/jpeg";
        throw ApiException.badRequest("FILE_TYPE", "Only PDF, PNG and JPEG files can be uploaded.");
    }

    private static boolean starts(byte[] d, int... magic) {
        if (d.length < magic.length) return false;
        for (int i = 0; i < magic.length; i++) {
            if ((d[i] & 0xff) != magic[i]) return false;
        }
        return true;
    }
}
