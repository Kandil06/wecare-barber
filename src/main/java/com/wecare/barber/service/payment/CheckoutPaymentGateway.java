package com.wecare.barber.service.payment;

import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.PaymentMethod;

/**
 * A provider whose customers pay on the provider's own hosted page (Paymob). Starting a payment returns the page to
 * send the customer to; the deposit is marked paid later, only when the provider's signed webhook confirms it.
 */
public interface CheckoutPaymentGateway extends PaymentGateway {

    /**
     * @param reference our unique reference for this attempt (sent to the provider and echoed back by its webhook)
     * @return the URL of the provider's checkout page
     */
    String startCheckout(Booking booking, PaymentMethod method, String reference);

    /** Hosted-checkout providers never charge directly. */
    @Override
    default String charge(PaymentMethod method, java.math.BigDecimal amount, String currency, String description) {
        throw new PaymentFailedException("This provider uses a hosted checkout page");
    }
}
