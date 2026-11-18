package com.wecare.barber.push;

import com.wecare.barber.domain.NotificationType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;

/**
 * Short push title and body for each notification type, in English and Arabic. The in-app inbox texts live in
 * static/i18n.js (n_* keys); these follow them. A type without its own text here (for example one added later)
 * gets a generic "new notification" message, so a push is never blank.
 */
@Component
public class PushMessages {

    public record Text(String title, String body) {
    }

    private static final DateTimeFormatter WHEN_EN = DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter WHEN_AR = DateTimeFormatter.ofPattern("d/M HH:mm", Locale.ENGLISH); // Latin digits, as in the app

    private final String currencyEn;
    private final String currencyAr;

    public PushMessages(@Value("${app.region.currency-label:EGP}") String currencyEn,
                        @Value("${app.region.currency-label-ar:}") String currencyAr) {
        this.currencyEn = currencyEn;
        this.currencyAr = currencyAr == null || currencyAr.isBlank() ? currencyEn : currencyAr;
    }

    /** language "en" or "ar"; anything else (unknown) gets the English and Arabic text together. */
    public Text build(PushEvent e, String language) {
        if ("ar".equals(language)) return ar(e);
        if ("en".equals(language)) return en(e);
        Text en = en(e), ar = ar(e);
        return new Text(en.title() + " · " + ar.title(), en.body() + "\n" + ar.body());
    }

    Text en(PushEvent e) {
        Map<String, String> v = vars(e, WHEN_EN, currencyEn);
        boolean refund = hasAmount(e);
        return switch (e.type()) {
            case DEPOSIT_DUE -> text("Booking confirmed", "{shop} confirmed your booking on {when}. Pay the {amount} booking fee to secure it.", v);
            case BOOKING_CANCELLED_BY_SHOP -> text("Booking cancelled", refund
                    ? "{shop} cancelled your booking on {when}. Your {amount} booking fee will be refunded."
                    : "{shop} cancelled your booking on {when}.", v);
            case DEPOSIT_REFUNDED -> text("Booking fee refunded", "Your {amount} booking fee for {shop} has been refunded.", v);
            case REVIEW_REQUEST -> text("Rate your visit", "How was your visit to {shop}? Tap to rate it.", v);
            case VERIFICATION_SUBMITTED -> text("ID to review", "{note} sent their ID for review.", v);
            case VERIFICATION_APPROVED -> text("ID verified", "Your ID is verified. Your shop is now visible to customers.", v);
            case VERIFICATION_REJECTED -> text("ID not accepted", "Your ID was not accepted: {note}. Please send it again.", v);
            case BOOKING_REMINDER -> text("Appointment reminder", "Your appointment at {shop} is on {when}.", v);
            case BOOKING_RESCHEDULED -> text("Booking moved", "A customer moved their booking at {shop} to {when}.", v);
            case BOOKING_CONFIRMED -> text("Booking confirmed", "{shop} confirmed your booking on {when}. See you then!", v);
            case NEW_BOOKING -> text("New booking", "New booking at {shop} on {when}. Open your dashboard to confirm it.", v);
            case BOOKING_EXPIRED -> text("Booking not confirmed", "{shop} didn't confirm your booking on {when} in time, so it was cancelled. Please choose another time or shop.", v);
            case BOOKING_NUDGE -> nudge(NudgeMessages.byKey(e.note()).titleEn(), NudgeMessages.byKey(e.note()).bodyEn(), e);
            default -> text("We Care", "You have a new notification.", v);
        };
    }

    Text ar(PushEvent e) {
        Map<String, String> v = vars(e, WHEN_AR, currencyAr);
        boolean refund = hasAmount(e);
        return switch (e.type()) {
            case DEPOSIT_DUE -> text("تم تأكيد الحجز", "أكّد {shop} حجزك يوم {when}. ادفع رسوم الحجز {amount} لتثبيت موعدك.", v);
            case BOOKING_CANCELLED_BY_SHOP -> text("تم إلغاء الحجز", refund
                    ? "ألغى {shop} حجزك يوم {when}. سيتم رد رسوم الحجز {amount}."
                    : "ألغى {shop} حجزك يوم {when}.", v);
            case DEPOSIT_REFUNDED -> text("تم رد رسوم الحجز", "تم رد رسوم الحجز {amount} الخاص بحجزك في {shop}.", v);
            case REVIEW_REQUEST -> text("قيّم زيارتك", "كيف كانت زيارتك إلى {shop}؟ اضغط لتقييمها.", v);
            case VERIFICATION_SUBMITTED -> text("بطاقة للمراجعة", "أرسل {note} بطاقته للمراجعة.", v);
            case VERIFICATION_APPROVED -> text("تم التحقق من البطاقة", "تم التحقق من بطاقتك. محلك ظاهر الآن للعملاء.", v);
            case VERIFICATION_REJECTED -> text("لم يتم قبول البطاقة", "لم يتم قبول بطاقتك: {note}. يُرجى إرسالها مرة أخرى.", v);
            case BOOKING_REMINDER -> text("تذكير بموعدك", "موعدك في {shop} يوم {when}.", v);
            case BOOKING_RESCHEDULED -> text("تم تغيير موعد حجز", "غيّر عميل موعد حجزه في {shop} إلى {when}.", v);
            case BOOKING_CONFIRMED -> text("تم تأكيد الحجز", "أكّد {shop} حجزك يوم {when}. في انتظارك!", v);
            case NEW_BOOKING -> text("حجز جديد", "حجز جديد في {shop} يوم {when}. افتح لوحة التحكم لتأكيده.", v);
            case BOOKING_EXPIRED -> text("لم يتم تأكيد الحجز", "لم يؤكد {shop} حجزك يوم {when} في الوقت المناسب، فتم إلغاؤه. يُرجى اختيار موعد أو محل آخر.", v);
            case BOOKING_NUDGE -> nudge(NudgeMessages.byKey(e.note()).titleAr(), NudgeMessages.byKey(e.note()).bodyAr(), e);
            default -> text("We Care", "لديك إشعار جديد.", v);
        };
    }

    /** Nudge texts may name the last shop; a returning message without a shop name reads fine with it left out. */
    private static Text nudge(String title, String body, PushEvent e) {
        String shop = e.shopName() == null || e.shopName().isBlank() ? null : e.shopName();
        return new Text(fill(title, shop), fill(body, shop));
    }

    private static String fill(String s, String shop) {
        return shop != null ? s.replace("{shop}", shop) : s.replace(" {shop}", "").replace("{shop} ", "").replace("{shop}", "");
    }

    private static boolean hasAmount(PushEvent e) {
        return e.amount() != null && e.amount().signum() > 0;
    }

    private static Map<String, String> vars(PushEvent e, DateTimeFormatter when, String currency) {
        return Map.of(
                "shop", e.shopName() == null ? "" : e.shopName(),
                "when", e.bookingStart() == null ? "" : when.format(e.bookingStart()),
                "amount", e.amount() == null ? "" : money(e.amount()) + " " + currency,
                "note", e.note() == null ? "" : e.note());
    }

    private static String money(BigDecimal amount) {
        return amount.stripTrailingZeros().toPlainString();
    }

    private static Text text(String title, String template, Map<String, String> vars) {
        String body = template;
        for (Map.Entry<String, String> v : vars.entrySet()) body = body.replace("{" + v.getKey() + "}", v.getValue());
        return new Text(title, body);
    }
}
