package com.wecare.barber;

import com.wecare.barber.service.payment.PaymentGateway;
import com.wecare.barber.service.payment.PaymobGateway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/** PAYMENT_PROVIDER=paymob with every setting present: the app starts with Paymob as its only gateway. */
@SpringBootTest(properties = {"app.payments.provider=paymob",
        "app.payments.paymob.secret-key=sk_test", "app.payments.paymob.public-key=pk_test",
        "app.payments.paymob.hmac-secret=hmac_test", "app.payments.paymob.integration-ids=1,2",
        "app.public-url=https://wecare.example"})
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class PaymobStartupTest {

    @Autowired
    PaymentGateway gateway;
    @Autowired
    MockMvc mvc;

    @Test
    void paymobIsTheGateway() throws Exception {
        assertThat(gateway).isInstanceOf(PaymobGateway.class);
        mvc.perform(get("/api/config/app"))
                .andExpect(jsonPath("$.paymentsEnabled").value(true))
                .andExpect(jsonPath("$.paymentProvider").value("paymob"));
    }
}
