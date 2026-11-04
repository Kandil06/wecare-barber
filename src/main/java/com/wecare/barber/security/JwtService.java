package com.wecare.barber.security;

import com.wecare.barber.domain.Role;
import com.wecare.barber.domain.User;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;

@Service
public class JwtService {

    private final SecretKey key;
    private final Duration ttl;

    /** The public development secret from application.yml. Anyone could sign admin tokens with it. */
    static final String DEV_SECRET_PREFIX = "dev-only-";

    public JwtService(@Value("${app.jwt.secret}") String secret,
                      @Value("${app.jwt.ttl:P7D}") Duration ttl,
                      Environment env) {
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("app.jwt.secret must be at least 32 bytes");
        }
        if (env.matchesProfiles("prod") && secret.startsWith(DEV_SECRET_PREFIX)) {
            throw new IllegalStateException("The development JWT secret can't be used in production: set APP_JWT_SECRET");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.ttl = ttl;
    }

    public String issue(User user) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(user.getId().toString())
                .claim("email", user.getEmail())
                .claim("role", user.getRole().name())
                .claim("tv", user.getTokenVersion())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ttl)))
                .signWith(key)
                .compact();
    }

    /** A verified token: who it was issued to, and the account's token version at that time. */
    public record ParsedToken(AuthUser user, int tokenVersion) {
    }

    public Optional<AuthUser> parse(String token) {
        return parseWithVersion(token).map(ParsedToken::user);
    }

    /** Like parse, plus the "tv" claim; tokens issued before it existed count as version 0. */
    public Optional<ParsedToken> parseWithVersion(String token) {
        try {
            Claims c = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            AuthUser user = new AuthUser(Long.valueOf(c.getSubject()), c.get("email", String.class),
                    Role.valueOf(c.get("role", String.class)));
            Integer tv = c.get("tv", Integer.class);
            return Optional.of(new ParsedToken(user, tv == null ? 0 : tv));
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
