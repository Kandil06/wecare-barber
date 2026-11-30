package com.wecare.barber.service;

import com.wecare.barber.web.ApiException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhoneNumbersTest {

    private final PhoneNumbers phones = new PhoneNumbers("+20", "1[0125][0-9]{8}");

    @Test
    void acceptsEgyptianMobilesInTheUsualForms() {
        for (String p : new String[]{"01012345678", "010 1234-5678", "+201012345678", "00201012345678", "201012345678", "٠١٠١٢٣٤٥٦٧٨"}) {
            assertThat(phones.mobile(p)).as(p).contains("+201012345678");
        }
        assertThat(phones.mobile("01512345678")).contains("+201512345678");
    }

    @Test
    void refusesAnythingElse() {
        for (String p : new String[]{null, "", " ", "0223456789", "01312345678", "0101234567", "010123456789",
                "+966501234567", "+20101234567x", "javascript:alert(1)"}) {
            assertThat(phones.mobile(p)).as(String.valueOf(p)).isEmpty();
        }
        assertThatThrownBy(() -> phones.requireMobile("123")).isInstanceOf(ApiException.class);
    }
}
