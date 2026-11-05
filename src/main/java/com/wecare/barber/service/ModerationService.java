package com.wecare.barber.service;

import com.wecare.barber.domain.Role;
import com.wecare.barber.domain.User;
import com.wecare.barber.dto.Dtos.AccountResponse;
import com.wecare.barber.repo.DeviceTokenRepository;
import com.wecare.barber.repo.UserRepository;
import com.wecare.barber.security.AuthUser;
import com.wecare.barber.web.ApiException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;

/** Account moderation for admins and moderators: search accounts, ban/unban, and (admin only) promote moderators. */
@Service
@Transactional
public class ModerationService {

    private static final int MAX_RESULTS = 50;

    private final UserRepository users;
    private final TwoFactorService twoFactor;
    private final Clock clock;
    private final DeviceTokenRepository deviceTokens;

    public ModerationService(UserRepository users, TwoFactorService twoFactor, Clock clock,
                             DeviceTokenRepository deviceTokens) {
        this.users = users;
        this.deviceTokens = deviceTokens;
        this.twoFactor = twoFactor;
        this.clock = clock;
    }

    /** banned=true lists only banned accounts (q ignored); otherwise searches all accounts, newest first. */
    @Transactional(readOnly = true)
    public List<AccountResponse> listAccounts(String q, boolean banned) {
        List<User> found = banned
                ? users.findByBannedAtIsNotNullAndDeletedAtIsNullOrderByBannedAtDesc().stream().limit(MAX_RESULTS).toList()
                : users.search(q == null ? "" : q.trim().toLowerCase(), PageRequest.of(0, MAX_RESULTS));
        return found.stream().map(AccountResponse::of).toList();
    }

    public AccountResponse ban(AuthUser caller, Long id, String reason) {
        if (caller.id().equals(id)) {
            throw ApiException.badRequest("You cannot ban your own account");
        }
        User user = load(id);
        if (user.getRole() == Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Admin accounts cannot be banned");
        }
        if (user.getRole() == Role.MODERATOR && caller.role() != Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Only an admin can ban a moderator");
        }
        if (user.isBanned()) {
            throw ApiException.conflict("This account is already banned");
        }
        user.ban(Instant.now(clock), reason.trim());
        user.bumpTokenVersion();
        twoFactor.forgetUser(user.getId());
        deviceTokens.deleteByUser(user.getId()); // a banned account's phones stop getting pushes
        return AccountResponse.of(user);
    }

    public AccountResponse unban(AuthUser caller, Long id) {
        User user = load(id);
        if (user.getRole() == Role.MODERATOR && caller.role() != Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Only an admin can unban a moderator");
        }
        if (!user.isBanned()) {
            throw ApiException.conflict("This account is not banned");
        }
        user.unban();
        return AccountResponse.of(user);
    }

    /** Admin only: switches an account between CUSTOMER and MODERATOR. */
    public AccountResponse setRole(AuthUser caller, Long id, Role role) {
        if (caller.role() != Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Only an admin can change roles");
        }
        if (role != Role.CUSTOMER && role != Role.MODERATOR) {
            throw ApiException.badRequest("Role can only be set to CUSTOMER or MODERATOR");
        }
        User user = load(id);
        if (user.getRole() != Role.CUSTOMER && user.getRole() != Role.MODERATOR) {
            throw ApiException.badRequest("Only customer and moderator accounts can change role");
        }
        if (user.isBanned()) {
            throw ApiException.badRequest("Unban this account before changing its role");
        }
        user.setRole(role);
        return AccountResponse.of(user);
    }

    private User load(Long id) {
        return users.findById(id).filter(u -> !u.isDeleted()).orElseThrow(() -> ApiException.notFound("Account"));
    }
}
