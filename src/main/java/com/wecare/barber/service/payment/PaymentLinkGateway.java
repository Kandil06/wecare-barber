package com.wecare.barber.service.payment;

import com.wecare.barber.domain.Booking;
import com.wecare.barber.domain.PaymentMethod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;

/**
 * A fixed payment-link page (for example a Paymob "payme" page). The customer is sent there to pay the booking fee,
 * but the page never tells the server about the payment: the deposit stays DUE until an admin checks the provider's
 * dashboard and marks it paid (POST /api/admin/bookings/{id}/deposit-paid). Refunds are done by hand on the
 * provider's dashboard too; the server only logs them.
 */
@Component
@ConditionalOnProperty(name = "app.payments.provider", havingValue = "link")
public class PaymentLinkGateway implements CheckoutPaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(PaymentLinkGateway.class);

    private final String url;

    public PaymentLinkGateway(@Value("${app.payments.link.url:}") String url) {
        String u = url == null ? "" : url.trim();
        if (!u.startsWith("https://")) {
            throw new IllegalStateException(
                    "app.payments.provider=link needs PAYMENT_LINK_URL set to the https:// payment page");
        }
        this.url = u;
    }

    public String url() {
        return url;
    }

    @Override
    public String startCheckout(Booking booking, PaymentMethod method, String reference) {
        return url;
    }

    @Override
    public void refund(String reference, BigDecimal amount) {
        log.warn("Payment link: refund {} for payment {} BY HAND in the provider's dashboard", amount, reference);
    }
}
