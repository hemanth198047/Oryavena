package com.oryavena.pharmacy;

import com.oryavena.notification.Notifications;
import com.oryavena.patient.PatientAccess;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/** Order facts shared by both sides. */
@Component
public class Orders {
    private final JdbcClient db;
    private final Notifications notifications;
    private final Stock stock;

    public Orders(JdbcClient db, Notifications notifications, Stock stock) {
        this.db = db;
        this.notifications = notifications;
        this.stock = stock;
    }

    public List<Map<String, Object>> lines(UUID orderId) {
        return db.sql("""
                        select p.id "productId", p.name, p.strength, p.form, l.quantity, l.unit_price_minor "unitPriceMinor",
                               l.substitute, l.note
                        from order_line l join product p on p.id = l.product_id where l.order_id = ? order by p.name""")
                .param(orderId).query().listOfRows();
    }

    void tellPatient(UUID patientId, String message) {
        db.sql("""
                        select p.owner_user_id from patient p where p.id = :p and p.owner_user_id is not null
                        union select g.user_id from patient p join patient_guardian g on g.patient_id = p.id
                          where p.id = :p and g.ended_at is null and %s""".formatted(PatientAccess.MINOR))
                .param("p", patientId).query(UUID.class).list()
                .forEach(u -> notifications.send(u, message, "/pharmacy"));
    }

    void tellPharmacy(UUID facilityId, String message) {
        db.sql("""
                        select m.user_id from membership m join facility f on f.org_id = m.org_id
                        where f.id = ? and m.status = 'ACTIVE' and m.role = 'PHARMACIST'
                          and (m.branch_id is null or m.branch_id = f.branch_id)""")
                .param(facilityId).query(UUID.class).list()
                .forEach(u -> notifications.send(u, message, "/dispensary"));
    }

    /** A withdrawn prescription must not be handed out, wherever its order has got to. */
    @Transactional
    public void prescriptionCancelled(UUID prescriptionId) {
        db.sql("""
                        update pharmacy_order set status = 'CANCELLED', status_reason = 'The prescription was cancelled',
                          updated_at = now() where prescription_id = ? and status not in ('COMPLETED','REJECTED','CANCELLED')
                        returning id, facility_id""").param(prescriptionId).query().listOfRows()
                .forEach(o -> {
                    stock.release((UUID) o.get("id"));
                    tellPharmacy((UUID) o.get("facility_id"), "A prescription was cancelled. Do not dispense its order");
                });
    }
}
