package com.wecare.barber.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Set;

/**
 * Limits how often one network (client IP) may call the login, sign-up, code and password-reset endpoints.
 * Runs inside the Spring Security chain right after CORS (see SecurityConfig), so the request has passed the firewall
 * and a 429 still carries the CORS headers the mobile app needs to read it. Its automatic registration as a plain
 * servlet filter is switched off. Limits are generous because Egyptian mobile networks put many people behind one IP.
 */
@Component
public class AuthRateLimitFilter extends OncePerRequestFilter {

    /** Endpoints where someone guesses a password or code. */
    private static final Set<String> ATTEMPT_PATHS = Set.of(
            "/api/auth/login", "/api/auth/login/verify", "/api/auth/register/verify", "/api/auth/password/reset");
    /** Endpoints that send an email. */
    private static final Set<String> EMAIL_PATHS = Set.of(
            "/api/auth/register", "/api/auth/register/owner", "/api/auth/register/resend", "/api/auth/login/resend",
            "/api/auth/password/forgot", "/api/auth/password/forgot/resend");

    private static final String BODY =
            "{\"status\":429,\"detail\":\"Too many attempts from this network. Please try again later.\"}";

    private final RateLimiter limiter;
    private final int attemptLimit;
    private final Duration attemptWindow;
    private final int emailLimit;
    private final Duration emailWindow;

    public AuthRateLimitFilter(RateLimiter limiter,
                               @Value("${app.rate-limit.attempts-per-ip:60}") int attemptLimit,
                               @Value("${app.rate-limit.attempts-window:PT10M}") Duration attemptWindow,
                               @Value("${app.rate-limit.emails-per-ip:20}") int emailLimit,
                               @Value("${app.rate-limit.emails-window:PT1H}") Duration emailWindow) {
        this.limiter = limiter;
        this.attemptLimit = attemptLimit;
        this.attemptWindow = attemptWindow;
        this.emailLimit = emailLimit;
        this.emailWindow = emailWindow;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) return true;
        String path = path(request);
        return !ATTEMPT_PATHS.contains(path) && !EMAIL_PATHS.contains(path);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean attempt = ATTEMPT_PATHS.contains(path(request));
        int limit = attempt ? attemptLimit : emailLimit;
        Duration window = attempt ? attemptWindow : emailWindow;
        String key = (attempt ? "ip-attempt:" : "ip-email:") + clientIp(request);
        if (!limiter.tryAcquire(key, limit, window)) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", String.valueOf(window.toSeconds()));
            response.setContentType("application/problem+json");
            response.setCharacterEncoding("UTF-8");
            response.getWriter().write(BODY);
            return;
        }
        chain.doFilter(request, response);
    }

    /** The decoded path, as Spring MVC matches it, so "/api/auth/%6Cogin" counts as "/api/auth/login". */
    private static String path(HttpServletRequest request) {
        return UrlPathHelper.defaultInstance.getPathWithinApplication(request);
    }

    /**
     * The remote address or, when that is this machine or the Docker network (Caddy, which overwrites
     * X-Forwarded-For with the real client IP), the first X-Forwarded-For value.
     */
    public static String clientIp(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank() && isLocal(remote)) {
            String first = forwarded.split(",", 2)[0].trim();
            if (!first.isEmpty()) return first;
        }
        return remote;
    }

    private static boolean isLocal(String address) {
        // Only literal IPs are parsed, so this never does a DNS lookup.
        if (address == null || !address.matches("[0-9a-fA-F:.]+")) return false;
        try {
            InetAddress a = InetAddress.getByName(address);
            return a.isLoopbackAddress() || a.isSiteLocalAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }
}
