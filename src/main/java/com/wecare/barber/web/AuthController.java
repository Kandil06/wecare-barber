package com.wecare.barber.web;

import com.wecare.barber.dto.Dtos.*;
import com.wecare.barber.security.AuthUser;
import com.wecare.barber.service.AccountDeletionService;
import com.wecare.barber.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService auth;
    private final AccountDeletionService deletion;

    public AuthController(AuthService auth, AccountDeletionService deletion) {
        this.auth = auth;
        this.deletion = deletion;
    }

    /** Register a customer, or a barber / salon owner with role = SHOP_OWNER. */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest req) {
        return auth.register(req);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest req) {
        return auth.login(req);
    }

    @PostMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody ChangePasswordRequest req) {
        auth.changePassword(user.id(), req);
    }

    /** Permanently deletes the caller's account (see AccountDeletionService for exactly what is erased). */
    @PostMapping("/delete-account")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAccount(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody DeleteAccountRequest req) {
        deletion.delete(user.id(), req.password());
    }

    @GetMapping("/me")
    public UserResponse me(@AuthenticationPrincipal AuthUser user) {
        return auth.me(user.id());
    }
}
