package com.wecare.barber.web;

import com.wecare.barber.dto.Dtos.*;
import com.wecare.barber.domain.User;
import com.wecare.barber.security.AuthUser;
import com.wecare.barber.security.JwtService;
import com.wecare.barber.service.AccountDeletionService;
import com.wecare.barber.service.AuthService;
import com.wecare.barber.service.PasswordResetService;
import com.wecare.barber.service.TwoFactorService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService auth;
    private final AccountDeletionService deletion;
    private final PasswordResetService passwordReset;
    private final TwoFactorService twoFactor;
    private final JwtService jwt;

    public AuthController(AuthService auth, AccountDeletionService deletion, PasswordResetService passwordReset,
                          TwoFactorService twoFactor, JwtService jwt) {
        this.auth = auth;
        this.deletion = deletion;
        this.passwordReset = passwordReset;
        this.twoFactor = twoFactor;
        this.jwt = jwt;
    }

    /** Register a customer. Barbers / salon owners use /register/owner. */
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse register(@Valid @RequestBody RegisterRequest req) {
        return auth.register(req);
    }

    /**
     * Register a barber / salon owner. Multipart form: the account fields, city, area, address, latitude, longitude,
     * idNumber, front (photo or PDF, required) and back (optional), 5 MB each. Answers like /register.
     */
    @PostMapping(value = "/register/owner", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse registerOwner(@Valid @ModelAttribute OwnerRegisterForm form) {
        return auth.registerOwner(form);
    }

    /** Step 2 of sign-up when the answer to /register said twoFactorRequired: the emailed code creates the account. */
    @PostMapping("/register/verify")
    public AuthResponse registerVerify(@Valid @RequestBody VerifyLoginRequest req) {
        return auth.registerVerify(req);
    }

    @PostMapping("/register/resend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void registerResend(@Valid @RequestBody ResendCodeRequest req) {
        auth.registerResend(req);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest req) {
        return auth.login(req);
    }

    /** Step 2 of login when the answer to /login said twoFactorRequired. */
    @PostMapping("/login/verify")
    public AuthResponse verifyLogin(@Valid @RequestBody VerifyLoginRequest req) {
        return auth.verifyLogin(req);
    }

    @PostMapping("/login/resend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void resendCode(@Valid @RequestBody ResendCodeRequest req) {
        auth.resendCode(req);
    }

    /** Logs out every other device; the answer carries a fresh token for this one. */
    @PostMapping("/password")
    public AuthResponse changePassword(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody ChangePasswordRequest req) {
        return auth.changePassword(user.id(), req);
    }

    /** Swaps the caller's token for a new one with a fresh expiry. */
    @PostMapping("/refresh")
    public AuthResponse refresh(@AuthenticationPrincipal AuthUser user) {
        return auth.refresh(user.id());
    }

    /** "Forgot password", step 1: emails a code if the address has an account (the answer never says whether it does). */
    @PostMapping("/password/forgot")
    public AuthResponse forgotPassword(@Valid @RequestBody ForgotPasswordRequest req) {
        return passwordReset.start(req.email());
    }

    @PostMapping("/password/forgot/resend")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void forgotPasswordResend(@Valid @RequestBody ResendCodeRequest req) {
        passwordReset.resend(req.challengeId());
    }

    /** "Forgot password", step 2: the emailed code sets the new password and logs the user in. */
    @PostMapping("/password/reset")
    public AuthResponse resetPassword(@Valid @RequestBody ResetPasswordRequest req) {
        User user = passwordReset.reset(req.challengeId(), req.code(), req.newPassword());
        AuthResponse ok = new AuthResponse(jwt.issue(user), UserResponse.of(user));
        return req.trustDevice() ? ok.withDeviceToken(twoFactor.trustDevice(user)) : ok;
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
