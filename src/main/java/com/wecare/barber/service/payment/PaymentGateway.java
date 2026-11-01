package com.wecare.barber.service.payment;

import com.wecare.barber.domain.PaymentMethod;

import java.math.BigDecimal;

/**
 * Charges and refunds deposits. Plug in a real provider (for Egypt, e.g. Paymob, which supports
 * cards, Apple Pay and mobile wallets) by adding another implementation of this interface.
 */
public interface PaymentGateway {

    /** Returns the provider's transaction reference. Throws {@link PaymentFailedException} if declined. */
    String charge(PaymentMethod method, BigDecimal amount, String currency, String description);

    void refund(String reference, BigDecimal amount);

    class PaymentFailedException extends RuntimeException {
        public PaymentFailedException(String message) {
            super(message);
        }
    }
}
