package com.wecare.barber.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import com.wecare.barber.domain.Role;
import com.wecare.barber.domain.VerificationStatus;
import com.wecare.barber.repo.UserRepository;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final UserRepository users;

    public JwtAuthFilter(JwtService jwtService, UserRepository users) {
        this.jwtService = jwtService;
        this.users = users;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith("Bearer ")) {
            // Tokens are valid for days, so load the account each time: it must still exist and not be banned,
            // its token version must match (a password change logs out other devices), and its role comes from
            // the database, so promoting or demoting a moderator takes effect at once.
            jwtService.parseWithVersion(header.substring(7))
                    .flatMap(t -> users.findById(t.user().id())
                            .filter(u -> u.getTokenVersion() == t.tokenVersion()))
                    .filter(u -> !u.isDeleted() && !u.isBanned())
                    .ifPresent(u -> {
                var user = new AuthUser(u.getId(), u.getEmail(), u.getRole());
                // A shop owner is only a full SHOP_OWNER once a moderator or admin has approved their ID.
                String authority = u.getRole() == Role.SHOP_OWNER && u.getVerificationStatus() != VerificationStatus.APPROVED
                        ? "ROLE_SHOP_OWNER_PENDING" : "ROLE_" + u.getRole().name();
                var auth = new UsernamePasswordAuthenticationToken(user, null, List.of(new SimpleGrantedAuthority(authority)));
                SecurityContextHolder.getContext().setAuthentication(auth);
            });
        }
        chain.doFilter(request, response);
    }
}
