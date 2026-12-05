package com.minerva.alpha.auth;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.minerva.alpha.auth.identity.IdentityProvider;
import com.minerva.alpha.auth.token.RefreshTokenService;
import com.minerva.alpha.auth.user.User;
import com.minerva.alpha.auth.user.UserIdentity;
import com.minerva.alpha.auth.user.UserIdentityRepository;
import com.minerva.alpha.auth.user.UserRepository;
import com.minerva.alpha.common.error.NotFoundException;
import com.minerva.alpha.common.event.UserDeletedEvent;

@Service
public class AccountService {

    private final UserRepository users;
    private final UserIdentityRepository identities;
    private final RefreshTokenService refreshTokens;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    AccountService(UserRepository users, UserIdentityRepository identities, RefreshTokenService refreshTokens,
            ApplicationEventPublisher events, Clock clock) {
        this.users = users;
        this.identities = identities;
        this.refreshTokens = refreshTokens;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public UserProfile profile(UUID userId) {
        User user = activeUser(userId);
        List<IdentityProvider> providers = identities.findByUserId(userId).stream()
                .map(UserIdentity::getProvider)
                .sorted()
                .toList();
        return new UserProfile(user.getId(), user.getEmail(), user.getDisplayName(), providers, user.getCreatedAt());
    }

    /**
     * Deletes the account (App Store guideline 5.1.1(v)): scrubs personal data, unlinks sign-in identities so the
     * same Google/Apple account would start fresh, and revokes all refresh tokens.
     *
     * <p>TODO(phase 6): also revoke the user's Apple tokens via Apple's REST API before App Store submission.
     */
    @Transactional
    public void delete(UUID userId) {
        User user = activeUser(userId);
        Instant now = clock.instant();
        user.markDeleted(now);
        identities.deleteByUserId(userId);
        refreshTokens.revokeAllForUser(userId);
        events.publishEvent(new UserDeletedEvent(userId));
    }

    private User activeUser(UUID userId) {
        return users.findById(userId)
                .filter(User::isActive)
                .orElseThrow(() -> new NotFoundException("User not found"));
    }

    public record UserProfile(
            UUID id,
            String email,
            String displayName,
            List<IdentityProvider> providers,
            Instant createdAt) {
    }
}
