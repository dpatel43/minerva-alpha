package com.minerva.alpha.auth;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.minerva.alpha.auth.identity.IdentityProvider;
import com.minerva.alpha.auth.identity.IdentityTokenVerifier;
import com.minerva.alpha.auth.identity.VerifiedIdentity;
import com.minerva.alpha.auth.token.AccessTokenService;
import com.minerva.alpha.auth.token.IssuedToken;
import com.minerva.alpha.auth.token.RefreshTokenService;
import com.minerva.alpha.auth.user.User;
import com.minerva.alpha.auth.user.UserIdentity;
import com.minerva.alpha.auth.user.UserIdentityRepository;
import com.minerva.alpha.auth.user.UserRepository;
import com.minerva.alpha.common.error.AuthenticationFailedException;
import com.minerva.alpha.common.event.UserRegisteredEvent;
import com.minerva.alpha.common.plan.UserPlanLookup;

/**
 * Sign-in with Google / Apple, token refresh and logout.
 */
@Service
public class AuthService {

    private static final int MAX_DISPLAY_NAME_LENGTH = 200;

    private final Map<IdentityProvider, IdentityTokenVerifier> verifiers = new EnumMap<>(IdentityProvider.class);
    private final UserRepository users;
    private final UserIdentityRepository identities;
    private final AccessTokenService accessTokens;
    private final RefreshTokenService refreshTokens;
    private final UserPlanLookup plans;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate transaction;
    private final Clock clock;

    AuthService(List<IdentityTokenVerifier> verifiers, UserRepository users, UserIdentityRepository identities,
            AccessTokenService accessTokens, RefreshTokenService refreshTokens, UserPlanLookup plans,
            ApplicationEventPublisher events, PlatformTransactionManager transactionManager, Clock clock) {
        verifiers.forEach(v -> this.verifiers.put(v.provider(), v));
        this.users = users;
        this.identities = identities;
        this.accessTokens = accessTokens;
        this.refreshTokens = refreshTokens;
        this.plans = plans;
        this.events = events;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    /**
     * Verifies a provider ID token and signs the user in, creating the account on first sign-in.
     *
     * <p>An unknown provider account is linked to an existing user when both share the same provider-verified email;
     * otherwise a new user (on the free plan) is created.
     *
     * @param rawNonce        required for Apple, ignored for Google
     * @param displayNameHint name supplied by the client (Apple only provides it to the app on first sign-in)
     */
    public TokenPair signIn(IdentityProvider provider, String idToken, String rawNonce, String displayNameHint) {
        IdentityTokenVerifier verifier = verifiers.get(provider);
        if (verifier == null) {
            throw new IllegalStateException("No verifier for " + provider);
        }
        // Verify before opening a DB transaction: it may fetch the provider's keys over the network.
        VerifiedIdentity identity = verifier.verify(idToken, rawNonce);
        return transaction.execute(status -> signInVerified(identity, displayNameHint));
    }

    private TokenPair signInVerified(VerifiedIdentity identity, String displayNameHint) {
        Instant now = clock.instant();
        var existing = identities.findByProviderAndProviderSubject(identity.provider(), identity.subject());
        User user;
        if (existing.isPresent()) {
            UserIdentity linked = existing.get();
            linked.recordLogin(identity.email(), identity.emailVerified(), now);
            user = users.findById(linked.getUserId())
                    .filter(User::isActive)
                    .orElseThrow(() -> new AuthenticationFailedException("Account is not active"));
        } else {
            user = identity.emailVerified()
                    ? users.findByEmailAndStatus(identity.email(), User.Status.ACTIVE).orElse(null)
                    : null;
            if (user == null) {
                user = users.save(User.create(
                        identity.emailVerified() ? identity.email() : null,
                        displayName(identity.name(), displayNameHint),
                        now));
                events.publishEvent(new UserRegisteredEvent(user.getId()));
            }
            identities.save(UserIdentity.link(user.getId(), identity.provider(), identity.subject(),
                    identity.email(), identity.emailVerified(), now));
        }
        return new TokenPairBuilder(user).withNewFamily();
    }

    /** Exchanges a refresh token for a new token pair (rotation). */
    @Transactional(noRollbackFor = AuthenticationFailedException.class)
    public TokenPair refresh(String refreshToken) {
        RefreshTokenService.Rotation rotation = refreshTokens.rotate(refreshToken);
        User user = users.findById(rotation.userId())
                .filter(User::isActive)
                .orElseThrow(() -> new AuthenticationFailedException("Account is not active"));
        return new TokenPairBuilder(user).withRefreshToken(rotation.newToken());
    }

    /** Revokes the refresh token's family. Unknown tokens are ignored so logout is idempotent. */
    public void logout(String refreshToken) {
        refreshTokens.revokeFamilyOf(refreshToken);
    }

    private static String displayName(String fromToken, String hint) {
        String name = fromToken != null && !fromToken.isBlank() ? fromToken : hint;
        if (name == null || name.isBlank()) {
            return null;
        }
        name = name.strip();
        return name.length() > MAX_DISPLAY_NAME_LENGTH ? name.substring(0, MAX_DISPLAY_NAME_LENGTH) : name;
    }

    private final class TokenPairBuilder {
        private final User user;

        TokenPairBuilder(User user) {
            this.user = user;
        }

        TokenPair withNewFamily() {
            return withRefreshToken(refreshTokens.issueNewFamily(user.getId()));
        }

        TokenPair withRefreshToken(IssuedToken refresh) {
            IssuedToken access = accessTokens.issue(user, plans.currentPlan(user.getId()));
            return new TokenPair(access.value(), access.expiresAt(), refresh.value(), refresh.expiresAt());
        }
    }
}
