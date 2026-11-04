package com.wecare.barber.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String DEV_SECRET = "dev-only-secret-change-me-0123456789abcdef";
    private static final String REAL_SECRET = "9f2c7a1e5b8d4f60a3c9e7b1d5f2a8c4e6b0d3f7a9c1e5b8";

    private static MockEnvironment env(String... profiles) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        return env;
    }

    @Test
    void productionRefusesTheDevelopmentSecret() {
        assertThatThrownBy(() -> new JwtService(DEV_SECRET, Duration.ofDays(30), env("prod")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_JWT_SECRET");
    }

    @Test
    void productionAcceptsARealSecret() {
        assertThatCode(() -> new JwtService(REAL_SECRET, Duration.ofDays(30), env("prod"))).doesNotThrowAnyException();
    }

    @Test
    void developmentMayUseTheDevelopmentSecret() {
        assertThatCode(() -> new JwtService(DEV_SECRET, Duration.ofDays(30), env("dev"))).doesNotThrowAnyException();
    }

    @Test
    void shortSecretsAreRefusedEverywhere() {
        assertThatThrownBy(() -> new JwtService("too-short", Duration.ofDays(30), env("dev")))
                .isInstanceOf(IllegalStateException.class);
    }
}
