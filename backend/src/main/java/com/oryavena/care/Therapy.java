package com.oryavena.care;

import com.oryavena.common.ApiException;
import com.oryavena.security.CurrentUser;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Credits and records shared by the provider and patient sides. Callers check access first. */
@Service
public class Therapy {
    record Refund(@Min(1) @Max(100) int sessions, @NotBlank @Size(max = 300) String reason) {
    }

    private final JdbcClient db;

    public Therapy(JdbcClient db) {
        this.db = db;
    }

    int balance(UUID enrolmentId) {
        return db.sql("select coalesce(sum(delta), 0) from credit_ledger where enrolment_id = ?").param(enrolmentId)
                .query(Integer.class).single();
    }

    void ledger(UUID enrolmentId, int delta, String reason, UUID sessionId, UUID actor) {
        db.sql("insert into credit_ledger(enrolment_id, delta, reason, session_id, actor_id) values (?,?,?,?,?)")
                .params(enrolmentId, delta, reason, sessionId, actor).update();
    }

    /** The provider's cancellation always returns the credit; the patient's only outside the notice period. */
    boolean cancel(UUID enrolmentId, UUID sessionId, boolean byProvider) {
        var e = db.sql("select cancel_hours from enrolment where id = ? for update").param(enrolmentId).query(Integer.class).single();
        var starts = db.sql("""
                        update therapy_session set status = 'CANCELLED' where id = ? and enrolment_id = ? and status = 'BOOKED'
                        returning starts_at""").params(sessionId, enrolmentId).query(Timestamp.class).optional()
                .orElseThrow(() -> ApiException.conflict("NOT_BOOKED", "That session cannot be cancelled.", "Refresh the list."));
        boolean back = byProvider || Instant.now().plus(e, ChronoUnit.HOURS).isBefore(starts.toInstant());
        if (back) {
            ledger(enrolmentId, 1, "SESSION_RETURNED", sessionId, CurrentUser.get().userId());
        }
        return back;
    }

    void requestRefund(UUID enrolmentId, Refund r) {
        var e = db.sql("select price_minor, sessions from enrolment where id = ? for update").param(enrolmentId).query().singleRow();
        if (balance(enrolmentId) < r.sessions()) {
            throw ApiException.conflict("NO_CREDITS", "Only unused sessions can be refunded.", "Enter fewer sessions.");
        }
        long amount = (Long) e.get("price_minor") * r.sessions() / (Integer) e.get("sessions");
        if (db.sql("""
                        insert into package_refund(id, enrolment_id, sessions, amount_minor, reason, requested_by)
                        values (?,?,?,?,?,?) on conflict do nothing""")
                .params(UUID.randomUUID(), enrolmentId, r.sessions(), amount, r.reason().trim(), CurrentUser.get().userId()).update() == 0) {
            throw ApiException.conflict("ALREADY_ASKED", "A refund request is already waiting.", "Wait for the decision.");
        }
    }

    List<Map<String, Object>> refunds(UUID enrolmentId) {
        return db.sql("""
                        select id, sessions, amount_minor "amountMinor", reason, status, reference from package_refund
                        where enrolment_id = ? order by created_at""").param(enrolmentId).query().listOfRows();
    }

    List<Map<String, Object>> sessions(UUID enrolmentId, boolean notes) {
        var list = db.sql("""
                        select id, starts_at "startsAt", ends_at "endsAt", mode, status from therapy_session
                        where enrolment_id = ? order by starts_at""").param(enrolmentId).query().listOfRows();
        if (notes) {
            list.forEach(s -> s.put("notes", db.sql("select note, at from session_note where session_id = ? order by at")
                    .param(s.get("id")).query().listOfRows()));
        }
        return list;
    }

    /** Clinical content: plan history, sessions with notes, scores and exercises. */
    Map<String, Object> record(UUID enrolmentId) {
        var m = new LinkedHashMap<String, Object>();
        m.put("plans", db.sql("""
                        select v.version, v.assessment, v.precautions, v.goals, v.created_at "at", u.display_name "author"
                        from care_plan_version v join app_user u on u.id = v.author_user_id where v.enrolment_id = ? order by v.version desc""")
                .param(enrolmentId).query().listOfRows());
        m.put("sessions", sessions(enrolmentId, true));
        m.put("scores", db.sql("select measure, score, at from outcome_score where enrolment_id = ? order by at")
                .param(enrolmentId).query().listOfRows());
        var exercises = db.sql("""
                        select id, title, instructions, per_day "perDay", stopped_at "stoppedAt" from exercise
                        where enrolment_id = ? order by created_at""").param(enrolmentId).query().listOfRows();
        exercises.forEach(x -> x.put("log", db.sql("""
                        select done_on::text "doneOn", pain, note from exercise_log where exercise_id = ? order by done_on desc limit 14""")
                .param(x.get("id")).query().listOfRows()));
        m.put("exercises", exercises);
        return m;
    }
}
