package com.wecare.barber;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

// JWT auth is custom, so the default in-memory user isn't needed.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class WeCareBarberApplication {

    public static void main(String[] args) {
        SpringApplication.run(WeCareBarberApplication.class, args);
    }
}
