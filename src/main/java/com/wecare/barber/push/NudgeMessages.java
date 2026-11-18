package com.wecare.barber.push;

import java.util.List;

/**
 * The rotating texts of the monthly "book your next visit" nudge (BookingNudgeJob), in English and Arabic.
 * Customers who booked before get an R* message (it may name their last shop, {shop}); customers who never
 * booked get an F* message. Each nudge a customer gets uses the next message, so nobody sees the same one twice
 * in a row. The notification's note holds the key (for example "R3"); the in-app inbox shows the same text from
 * static/i18n.js (n_BOOKING_NUDGE_R3 and so on), and NudgeMessagesTest checks the two stay in step.
 *
 * <p>The Arabic is light Egyptian colloquial on purpose: it is a friendly marketing nudge, not a transaction.
 * To change a text, change it here and in i18n.js. Adding a message is safe; removing one makes old inbox
 * entries with that key fall back to the first message.
 */
public final class NudgeMessages {

    public record Message(String key, String titleEn, String bodyEn, String titleAr, String bodyAr) {
    }

    /** For customers with at least one past booking; {shop} is the shop of their last booking. */
    static final List<Message> RETURNING = List.of(
            new Message("R0", "Time for a fresh cut? ✂️",
                    "It's been a while since your visit to {shop}. Your chair is waiting, book your next appointment.",
                    "وقت قصة جديدة؟ ✂️",
                    "بقالك فترة من آخر زيارة لـ {shop}. الكرسي مستنيك، احجز معادك الجاي."),
            new Message("R1", "Your hair called 📞",
                    "It says it misses {shop}. Book a slot before they fill up.",
                    "شعرك بيكلمك 📞",
                    "بيقولك {shop} وحشه. احجز معاد قبل ما المواعيد تتملي."),
            new Message("R2", "Looking sharp is a habit",
                    "A month already? Keep the look fresh and book your next visit to {shop}.",
                    "الشياكة عادة",
                    "عدّى شهر؟ حافظ على اللوك واحجز زيارتك الجاية في {shop}."),
            new Message("R3", "New month, new look 🌟",
                    "Treat yourself to a fresh style. Pick a time that suits you, it takes a minute.",
                    "شهر جديد، لوك جديد 🌟",
                    "دلّع نفسك بستايل جديد. اختار المعاد اللي يناسبك، مش هياخد غير دقيقة."),
            new Message("R4", "Someone misses you 💈",
                    "{shop} has free slots this week. Grab one in a few taps.",
                    "في حد وحشته 💈",
                    "{shop} عنده مواعيد فاضية الأسبوع ده. احجز واحد في ثواني."),
            new Message("R5", "Trim, color or a whole new style?",
                    "Whatever you're in the mood for, {shop} is one tap away.",
                    "تظبيط، صبغة ولا ستايل جديد خالص؟",
                    "أيًا كان المود، {shop} على بُعد ضغطة."),
            new Message("R6", "Don't wait for a bad hair day",
                    "Book ahead and walk in looking your best. No waiting in line.",
                    "متستناش يوم الشعر يبوظ",
                    "احجز بدري وادخل بأحسن شكل. من غير طوابير."),
            new Message("R7", "Self-care o'clock ⏰",
                    "You deserve a break. Book a relaxing session at {shop} today.",
                    "وقت الدلع ⏰",
                    "إنت تستاهل بريك. احجز جلسة مريحة في {shop} النهارده."));

    /** For customers who signed up but never booked. */
    static final List<Message> FIRST_TIME = List.of(
            new Message("F0", "Your first fresh cut awaits ✂️",
                    "Find a top-rated barber or salon near you and book in seconds.",
                    "أول قصة ليك مستنياك ✂️",
                    "لاقي أحسن حلاق أو صالون قريب منك واحجز في ثواني."),
            new Message("F1", "Ready for a new look?",
                    "Browse shops nearby, check their prices and pick a time that suits you.",
                    "جاهز للوك جديد؟",
                    "اتفرج على المحلات القريبة منك وأسعارها واختار المعاد اللي يناسبك."),
            new Message("F2", "Skip the waiting line",
                    "Book your appointment in the app and go straight to the chair.",
                    "قول باي للطوابير",
                    "احجز معادك من الأبلكيشن وادخل على الكرسي على طول."),
            new Message("F3", "Treat yourself 💈",
                    "A fresh haircut makes the whole week better. Find your barber or salon today.",
                    "دلّع نفسك 💈",
                    "قصة شعر جديدة بتحلّي الأسبوع كله. لاقي الحلاق أو الصالون بتاعك النهارده."));

    private NudgeMessages() {
    }

    /** The message for a customer's {@code n}-th nudge (any int; wraps around). */
    public static Message pick(boolean returning, long n) {
        List<Message> pool = returning ? RETURNING : FIRST_TIME;
        return pool.get((int) Math.floorMod(n, (long) pool.size()));
    }

    /** The message with this key; an unknown or missing key gets the first message of the matching kind. */
    public static Message byKey(String key) {
        for (Message m : RETURNING) if (m.key().equals(key)) return m;
        for (Message m : FIRST_TIME) if (m.key().equals(key)) return m;
        return key != null && key.startsWith("F") ? FIRST_TIME.get(0) : RETURNING.get(0);
    }

    static List<Message> all() {
        return java.util.stream.Stream.concat(RETURNING.stream(), FIRST_TIME.stream()).toList();
    }
}
