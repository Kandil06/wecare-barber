package com.wecare.barber.web;

import com.wecare.barber.service.payment.PaymobWebhookService;
import com.wecare.barber.service.payment.PaymobWebhookService.ReturnStatus;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Paymob endpoints. Both are public: Paymob's server calls the webhook (proved by its HMAC), and the customer's
 * browser lands on the return page after paying.
 */
@RestController
public class PaymobController {

    private final PaymobWebhookService webhooks;

    public PaymobController(PaymobWebhookService webhooks) {
        this.webhooks = webhooks;
    }

    /** Transaction processed callback. 401 on a bad HMAC; 200 otherwise (so Paymob stops retrying). */
    @PostMapping("/api/payments/paymob/webhook")
    public Map<String, String> webhook(@RequestBody(required = false) Map<String, Object> payload,
                                       @RequestParam(required = false) String hmac, HttpServletRequest request) {
        return Map.of("result", webhooks.handle(payload, hmac, request.getRemoteAddr()));
    }

    /**
     * Where Paymob sends the customer back. Shows the status from our database (set only by the webhook); Paymob's
     * own query parameters are used for nothing except choosing the "didn't go through" wording.
     */
    @GetMapping(value = "/payments/paymob/return", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> returnPage(@RequestParam(required = false) String ref,
                                             @RequestParam(required = false) String success) {
        ReturnStatus status = webhooks.returnStatus(ref);
        boolean declined = status == ReturnStatus.PENDING && "false".equalsIgnoreCase(success);
        String en, ar, refresh = "";
        if (status == ReturnStatus.PAID) {
            en = "Deposit paid ✓ Your booking is all set.";
            ar = "تم دفع العربون ✓ حجزك جاهز.";
        } else if (declined) {
            en = "The payment didn't go through. Nothing was charged; you can try again from your bookings.";
            ar = "لم تتم عملية الدفع. لم يتم خصم أي مبلغ، ويمكنك المحاولة مرة أخرى من حجوزاتك.";
        } else if (status == ReturnStatus.PENDING) {
            en = "We're confirming your payment… this page updates by itself.";
            ar = "جارٍ تأكيد الدفع… ستتحدث هذه الصفحة تلقائياً.";
            refresh = "<meta http-equiv=\"refresh\" content=\"5\">";
        } else {
            en = "We couldn't find this payment. Check your bookings for its status.";
            ar = "لم نجد عملية الدفع هذه. راجع حجوزاتك لمعرفة حالتها.";
        }
        String html = """
                <!doctype html>
                <html lang="ar" dir="rtl"><head><meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">%s
                <title>We Care</title>
                <style>
                  body{margin:0;font-family:system-ui,-apple-system,"Segoe UI",Tahoma,sans-serif;background:#f6efe6;color:#3b1f1f;
                       display:flex;min-height:100vh;align-items:center;justify-content:center;padding:16px;box-sizing:border-box}
                  .card{background:#fff;border-radius:16px;padding:28px 24px;max-width:420px;width:100%%;text-align:center;
                        box-shadow:0 4px 24px rgba(0,0,0,.08)}
                  p{font-size:1.05rem;line-height:1.6;margin:0 0 12px}
                  p.en{direction:ltr;color:#6b5a50}
                  a{display:inline-block;margin-top:12px;background:#6d1f2b;color:#fff;text-decoration:none;
                    padding:12px 22px;border-radius:999px;font-weight:600}
                </style></head>
                <body><div class="card"><p>%s</p><p class="en">%s</p>
                <a href="/#/bookings">حجوزاتي · My bookings</a></div></body></html>
                """.formatted(refresh, ar, en);
        return ResponseEntity.ok().contentType(new MediaType("text", "html", java.nio.charset.StandardCharsets.UTF_8))
                .body(html);
    }
}
