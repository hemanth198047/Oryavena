package com.oryavena.pharmacy;

import com.oryavena.common.ApiException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Reservation and consumption. Every method runs inside the caller's transaction. */
@Component
public class Stock {
    /** Expired stock and recalled batches are never usable. Alias the batch table {@code b}. */
    static final String USABLE = "b.recalled_at is null and b.expires_on > (now() at time zone 'Asia/Kolkata')::date";

    private final JdbcClient db;

    public Stock(JdbcClient db) {
        this.db = db;
    }

    /** Earliest expiry first. All lines or nothing. */
    void reserve(UUID orderId) {
        for (var line : db.sql("""
                        select l.product_id, l.quantity, p.name from order_line l join product p on p.id = l.product_id
                        where l.order_id = ? order by l.product_id""").param(orderId).query().listOfRows()) {
            int needed = (Integer) line.get("quantity");
            var batches = db.sql("select b.id, b.quantity - b.reserved as free from stock_batch b where b.product_id = ? and "
                            + USABLE + " and b.quantity > b.reserved order by b.expires_on, b.id for update")
                    .param(line.get("product_id")).query().listOfRows();
            for (var batch : batches) {
                int take = Math.min(needed, (Integer) batch.get("free"));
                if (take == 0) {
                    break;
                }
                db.sql("update stock_batch set reserved = reserved + ? where id = ?").params(take, batch.get("id")).update();
                db.sql("insert into order_reservation(order_id, batch_id, quantity) values (?,?,?)")
                        .params(orderId, batch.get("id"), take).update();
                needed -= take;
            }
            if (needed > 0) {
                throw ApiException.conflict("OUT_OF_STOCK", "Not enough usable stock of " + line.get("name") + ".",
                        "Change the quantity or choose another product.");
            }
        }
    }

    void release(UUID orderId) {
        db.sql("""
                        update stock_batch b set reserved = b.reserved - r.quantity from order_reservation r
                        where r.order_id = ? and r.batch_id = b.id""").param(orderId).update();
        db.sql("delete from order_reservation where order_id = ?").param(orderId).update();
    }

    /** Re-checks expiry and recall at the moment of handover. */
    void consume(UUID orderId, UUID actor) {
        if (db.sql("select count(*) from order_reservation r join stock_batch b on b.id = r.batch_id where r.order_id = ? and not ("
                + USABLE + ")").param(orderId).query(Integer.class).single() > 0) {
            throw ApiException.conflict("BATCH_UNUSABLE", "A reserved batch has expired or been recalled.",
                    "Cancel this order and prepare it again.");
        }
        db.sql("""
                        insert into stock_movement(batch_id, kind, quantity, order_id, actor_id)
                        select batch_id, 'DISPENSE', -quantity, order_id, ? from order_reservation where order_id = ?""")
                .params(actor, orderId).update();
        db.sql("""
                        update stock_batch b set quantity = b.quantity - r.quantity, reserved = b.reserved - r.quantity
                        from order_reservation r where r.order_id = ? and r.batch_id = b.id""").param(orderId).update();
        // Reservations are kept: they are the record of which batches went to whom, used for recalls.
    }
}
