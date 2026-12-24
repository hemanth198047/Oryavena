package com.oryavena.scheduling;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/** Each reminder is recorded first, so restarts and several instances do not repeat it. */
@Component
public class Reminders {
    private final JdbcClient db;
    private final Appointments appointments;

    public Reminders(JdbcClient db, Appointments appointments) {
        this.db = db;
        this.appointments = appointments;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 15_000)
    @Transactional
    public void run() {
        send("SOON", "Your visit is within two hours", """
                select id from appointment where status = 'BOOKED' and starts_at between now() and now() + interval '2 hours'""");
        send("DAY", "Reminder: you have a visit coming up", """
                select id from appointment where status = 'BOOKED'
                  and starts_at between now() + interval '2 hours' and now() + interval '24 hours'""");
        send("FOLLOW_UP", "A follow-up is due soon. Book when convenient", """
                select a.id from encounter e join encounter_version v on v.encounter_id = e.id and v.version = e.signed_version
                join appointment a on a.id = e.appointment_id
                where v.follow_up_on between current_date and current_date + 2
                  and not exists (select 1 from appointment n where n.patient_id = e.patient_id
                      and n.practitioner_id = e.practitioner_id and n.starts_at > a.starts_at and n.status <> 'CANCELLED')""");
    }

    private void send(String kind, String message, String due) {
        db.sql("insert into reminder_sent(appointment_id, kind) select t.id, ? from (" + due + ") t "
                        + "join appointment a on a.id = t.id where a.patient_id is not null on conflict do nothing returning appointment_id")
                .param(kind).query(UUID.class).list().forEach(id -> appointments.remind(id, message));
    }
}
