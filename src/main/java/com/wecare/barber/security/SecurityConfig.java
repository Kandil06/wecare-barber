package com.wecare.barber.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
public class SecurityConfig {

    /**
     * Pages and scripts come only from this server (no inline scripts). Inline styles are allowed because
     * app.js builds HTML with style="" attributes and the pages have <style> blocks. Fonts come from Google
     * Fonts; ID photos are shown from blob: URLs (fetched with the admin's token).
     */
    static final String CONTENT_SECURITY_POLICY = String.join("; ",
            "default-src 'self'",
            "script-src 'self'",
            "style-src 'self' 'unsafe-inline' https://fonts.googleapis.com",
            "font-src 'self' https://fonts.gstatic.com",
            "img-src 'self' data: blob:",
            "connect-src 'self'",
            "frame-ancestors 'none'",
            "base-uri 'self'",
            "form-action 'self'",
            // A PDF ID document opens as a blob: URL and inherits this policy; the browser's PDF viewer needs it.
            "object-src 'self' blob:");

    private final List<String> allowedOrigins;
    /** True only in the "h2" profile. The console must never be reachable on the real server. */
    private final boolean h2Console;

    public SecurityConfig(@Value("${app.cors.allowed-origins}") List<String> allowedOrigins,
                          @Value("${spring.h2.console.enabled:false}") boolean h2Console) {
        this.allowedOrigins = allowedOrigins;
        this.h2Console = h2Console;
    }

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, JwtAuthFilter jwtAuthFilter, AuthRateLimitFilter rateLimitFilter) throws Exception {
        if (h2Console) {
            http.authorizeHttpRequests(auth -> auth.requestMatchers("/h2-console/**").permitAll());
        }
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(c -> c.configurationSource(corsSource()))
                .headers(h -> {
                    // The H2 console uses frames; everywhere else the app is never framed.
                    if (h2Console) h.frameOptions(f -> f.sameOrigin());
                    else h.frameOptions(f -> f.deny());
                    h.referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN));
                    // The H2 console needs inline scripts and frames, so it gets no CSP (h2 profile only).
                    if (!h2Console) h.contentSecurityPolicy(c -> c.policyDirectives(CONTENT_SECURITY_POLICY));
                })
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/auth/register", "/api/auth/register/owner", "/api/auth/register/verify", "/api/auth/register/resend", "/api/auth/login", "/api/auth/login/verify", "/api/auth/login/resend", "/api/auth/password/forgot", "/api/auth/password/forgot/resend", "/api/auth/password/reset").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/shops/**", "/api/catalog/**", "/api/config/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        // Paymob: its server calls the webhook (checked by HMAC, not a login), the customer's browser
                        // comes back to the return page. Neither is in the auth rate limiter's paths.
                        .requestMatchers(HttpMethod.POST, "/api/payments/paymob/webhook").permitAll()
                        .requestMatchers(HttpMethod.GET, "/payments/paymob/return").permitAll()
                        .requestMatchers(HttpMethod.GET, "/", "/*.html", "/*.css", "/*.js", "/favicon.ico").permitAll()
                        // A shop owner whose ID isn't approved yet (SHOP_OWNER_PENDING, see JwtAuthFilter) can only send
                        // their ID and see its status; the rest of the owner dashboard opens once it's approved.
                        .requestMatchers("/api/owner/verification").hasAnyRole("SHOP_OWNER", "SHOP_OWNER_PENDING", "ADMIN")
                        .requestMatchers("/api/owner/**").hasAnyRole("SHOP_OWNER", "ADMIN")
                        // Money and platform numbers: admin only, never moderators (listed first so no wider rule can open them).
                        .requestMatchers("/api/admin/reports/**", "/api/admin/contracts/**", "/api/admin/bookings/**",
                                "/api/admin/payments/**", "/api/admin/payments.csv").hasRole("ADMIN")
                        // Moderators: ID checks, banning accounts and reported reviews. Everything else under /api/admin is admin-only.
                        .requestMatchers("/api/admin/verifications/**", "/api/admin/reviews/**").hasAnyRole("ADMIN", "MODERATOR")
                        .requestMatchers(HttpMethod.GET, "/api/admin/users").hasAnyRole("ADMIN", "MODERATOR")
                        // Shops tab: moderators can list and hide/unhide shops; "featured" stays admin-only.
                        .requestMatchers(HttpMethod.GET, "/api/admin/shops").hasAnyRole("ADMIN", "MODERATOR")
                        .requestMatchers(HttpMethod.POST, "/api/admin/shops/*/hide", "/api/admin/shops/*/unhide").hasAnyRole("ADMIN", "MODERATOR")
                        .requestMatchers(HttpMethod.POST, "/api/admin/users/*/ban", "/api/admin/users/*/unban").hasAnyRole("ADMIN", "MODERATOR")
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .addFilterAfter(rateLimitFilter, CorsFilter.class)
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    /** The iOS / Android apps load the UI from inside the app, so their requests come from these origins. */
    private CorsConfigurationSource corsSource() {
        CorsConfiguration cfg = new CorsConfiguration();
        cfg.setAllowedOrigins(allowedOrigins);
        cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cfg.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        cfg.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", cfg);
        return source;
    }

    /** The rate-limit filter runs inside the security chain only (see above), not a second time as a servlet filter. */
    @Bean
    FilterRegistrationBean<AuthRateLimitFilter> rateLimitFilterRegistration(AuthRateLimitFilter filter) {
        FilterRegistrationBean<AuthRateLimitFilter> reg = new FilterRegistrationBean<>(filter);
        reg.setEnabled(false);
        return reg;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
