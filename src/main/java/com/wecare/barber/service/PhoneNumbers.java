package com.wecare.barber.service;

import com.wecare.barber.web.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.regex.Pattern;

/** Phone numbers in international form. The country prefix and mobile format come from app.region. */
@Component
public class PhoneNumbers {

    private final String prefix;
    private final Pattern mobile;

    public PhoneNumbers(@Value("${app.region.phone-prefix}") String prefix,
                        @Value("${app.region.mobile-pattern}") String mobilePattern) {
        this.prefix = prefix;
        this.mobile = Pattern.compile(Pattern.quote(prefix) + "(?:" + mobilePattern + ")");
    }

    /** International form, so "010 0000 0003", "00201000000003" and "+201000000003" are the same phone. */
    public String normalize(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String p = phone.replaceAll("[\\s().\\-]", "");
        if (p.startsWith("00")) {
            p = "+" + p.substring(2);
        } else if (p.startsWith("0")) {
            p = prefix + p.substring(1);
        }
        return p.isBlank() ? null : p;
    }

    /** The number as "+201...", or empty when it isn't a valid mobile. Arabic digits and "201..." work too. */
    public Optional<String> mobile(String phone) {
        String p = normalize(westernDigits(phone));
        if (p == null) {
            return Optional.empty();
        }
        if (p.startsWith(prefix.substring(1))) {
            p = "+" + p;
        }
        return mobile.matcher(p).matches() ? Optional.of(p) : Optional.empty();
    }

    public String requireMobile(String phone) {
        return mobile(phone).orElseThrow(() -> ApiException.badRequest(
                "Enter a valid mobile number (" + prefix + "), so customers can contact you"));
    }

    private static String westernDigits(String s) {
        if (s == null) {
            return null;
        }
        StringBuilder out = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            out.append(Character.isDigit(c) ? (char) ('0' + Character.digit(c, 10)) : c);
        }
        return out.toString();
    }
}
