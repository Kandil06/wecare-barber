package com.wecare.barber.service.payment;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PaymobHmacTest {

    static final String SECRET = "test-hmac-secret";

    /** A transaction-processed "obj" shaped like Paymob's. */
    static Map<String, Object> sampleObj() {
        Map<String, Object> order = new LinkedHashMap<>();
        order.put("id", 4778239);
        order.put("merchant_order_id", "WC-1-0123456789abcdef01234567");
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("pan", "2346");
        source.put("sub_type", "MasterCard");
        source.put("type", "card");
        Map<String, Object> obj = new LinkedHashMap<>();
        obj.put("id", 192036465);
        obj.put("pending", false);
        obj.put("amount_cents", 10000);
        obj.put("success", true);
        obj.put("is_auth", false);
        obj.put("is_capture", false);
        obj.put("is_standalone_payment", true);
        obj.put("is_voided", false);
        obj.put("is_refunded", false);
        obj.put("is_3d_secure", true);
        obj.put("integration_id", 4097558);
        obj.put("has_parent_transaction", false);
        obj.put("order", order);
        obj.put("created_at", "2026-11-04T23:10:00.000000");
        obj.put("currency", "EGP");
        obj.put("source_data", source);
        obj.put("error_occured", false);
        obj.put("owner", 302852);
        return obj;
    }

    @Test
    void concatenatesTheDocumentedFieldsInOrder() {
        assertThat(PaymobHmac.concatenate(sampleObj())).isEqualTo(
                "10000" + "2026-11-04T23:10:00.000000" + "EGP" + "false" + "false" + "192036465" + "4097558"
                        + "true" + "false" + "false" + "false" + "true" + "false" + "4778239" + "302852" + "false"
                        + "2346" + "MasterCard" + "card" + "true");
    }

    @Test
    void validHmacPasses_independentlyComputed() throws Exception {
        Mac mac = Mac.getInstance("HmacSHA512");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
        String expected = HexFormat.of().formatHex(
                mac.doFinal(PaymobHmac.concatenate(sampleObj()).getBytes(StandardCharsets.UTF_8)));

        assertThat(PaymobHmac.sign(sampleObj(), SECRET)).isEqualTo(expected);
        assertThat(PaymobHmac.verify(sampleObj(), expected, SECRET)).isTrue();
        assertThat(PaymobHmac.verify(sampleObj(), expected.toUpperCase(), SECRET)).isTrue();
    }

    @Test
    void tamperedDataWrongSecretOrMissingHmacFail() {
        String hmac = PaymobHmac.sign(sampleObj(), SECRET);

        Map<String, Object> tampered = sampleObj();
        tampered.put("amount_cents", 1);
        assertThat(PaymobHmac.verify(tampered, hmac, SECRET)).isFalse();

        Map<String, Object> flipped = sampleObj();
        flipped.put("success", false);
        assertThat(PaymobHmac.verify(flipped, PaymobHmac.sign(sampleObj(), SECRET), SECRET)).isFalse();

        assertThat(PaymobHmac.verify(sampleObj(), hmac, "other-secret")).isFalse();
        assertThat(PaymobHmac.verify(sampleObj(), hmac.substring(1), SECRET)).isFalse();
        assertThat(PaymobHmac.verify(sampleObj(), null, SECRET)).isFalse();
        assertThat(PaymobHmac.verify(sampleObj(), hmac, "")).isFalse();
        assertThat(PaymobHmac.verify(null, hmac, SECRET)).isFalse();
    }
}
