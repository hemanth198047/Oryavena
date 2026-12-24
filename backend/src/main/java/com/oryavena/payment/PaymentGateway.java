package com.oryavena.payment;

import java.util.UUID;

/**
 * Adapter for a payment provider. A real provider creates an order here, collects money on its own pages and
 * reports the outcome with a signed webhook. None is integrated yet.
 */
public interface PaymentGateway {
    String name();

    /** Returns the provider's reference for this order. */
    String createOrder(UUID paymentId, long amountMinor);
}
