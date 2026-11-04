package com.wecare.barber.service.payment;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Checks the HMAC Paymob puts on its transaction-processed webhook: HMAC-SHA512 (hex) over the values of these fields
 * of the callback's "obj", in this order, joined without separators.
 */
public final class PaymobHmac {

    static final List<String> TRANSACTION_FIELDS = List.of(
            "amount_cents", "created_at", "currency", "error_occured", "has_parent_transaction", "id",
            "integration_id", "is_3d_secure", "is_auth", "is_capture", "is_refunded", "is_standalone_payment",
            "is_voided", "order.id", "owner", "pending", "source_data.pan", "source_data.sub_type",
            "source_data.type", "success");

    private PaymobHmac() {
    }

    /** The string Paymob signs, built from the webhook's "obj". */
    public static String concatenate(Map<String, Object> obj) {
        StringBuilder sb = new StringBuilder();
        for (String field : TRANSACTION_FIELDS) {
            Object v = value(obj, field);
            if (v != null) sb.append(v);
        }
        return sb.toString();
    }

    public static String sign(Map<String, Object> obj, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            return HexFormat.of().formatHex(mac.doFinal(concatenate(obj).getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Constant-time check. False when the secret or the received hmac is missing. */
    public static boolean verify(Map<String, Object> obj, String receivedHmac, String secret) {
        if (obj == null || secret == null || secret.isBlank() || receivedHmac == null || receivedHmac.isBlank()) {
            return false;
        }
        byte[] expected = sign(obj, secret).getBytes(StandardCharsets.US_ASCII);
        byte[] received = receivedHmac.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, received);
    }

    /** Reads "a.b" paths out of nested JSON maps. */
    @SuppressWarnings("unchecked")
    static Object value(Map<String, Object> obj, String path) {
        Object cur = obj;
        for (String part : path.split("\\.")) {
            if (!(cur instanceof Map<?, ?> m)) return null;
            cur = ((Map<String, Object>) m).get(part);
        }
        return cur;
    }
}
