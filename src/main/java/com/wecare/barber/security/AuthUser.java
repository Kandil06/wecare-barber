package com.wecare.barber.security;

import com.wecare.barber.domain.Role;

/** The authenticated caller, available in controllers via {@code @AuthenticationPrincipal}. */
public record AuthUser(Long id, String email, Role role) {
}
