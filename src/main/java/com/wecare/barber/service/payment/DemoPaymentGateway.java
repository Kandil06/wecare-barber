package com.wecare.barber.service.payment;

import com.wecare.barber.domain.PaymentMethod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

/** Approves every payment without moving money. Dev and app-store review only. */
@Component
@ConditionalOnProperty(name = "app.payments.provider", havingValue = "demo")
public class DemoPaymentGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(DemoPaymentGateway.class);

    @Override
    public String charge(PaymentMethod method, BigDecimal amount, String currency, String description) {
        String ref = "DEMO-" + UUID.randomUUID();
        log.info("Demo charge {} {} via {} for {} -> {}", amount, currency, method, description, ref);
        return ref;
    }

    @Override
    public void refund(String reference, BigDecimal amount) {
        log.info("Demo refund {} on {}", amount, reference);
    }
}
