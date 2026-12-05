package com.minerva.alpha.api.auth;

import java.time.Instant;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.minerva.alpha.auth.AuthService;
import com.minerva.alpha.auth.TokenPair;
import com.minerva.alpha.auth.identity.IdentityProvider;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Authentication")
class AuthController {

    private final AuthService authService;

    AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/google")
    @Operation(summary = "Sign in with a Google ID token")
    TokenResponse google(@Valid @RequestBody GoogleSignInRequest request) {
        return TokenResponse.from(authService.signIn(IdentityProvider.GOOGLE, request.idToken(), null, null));
    }

    @PostMapping("/apple")
    @Operation(summary = "Sign in with an Apple identity token",
            description = "nonce is the raw nonce whose SHA-256 (hex) was passed to Apple. fullName is only "
                    + "available to the app on the user's first Apple sign-in.")
    TokenResponse apple(@Valid @RequestBody AppleSignInRequest request) {
        return TokenResponse.from(
                authService.signIn(IdentityProvider.APPLE, request.idToken(), request.nonce(), request.fullName()));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Exchange a refresh token for a new token pair (the old refresh token is revoked)")
    TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return TokenResponse.from(authService.refresh(request.refreshToken()));
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Revoke a refresh token (and every token rotated from the same sign-in)")
    void logout(@Valid @RequestBody RefreshRequest request) {
        authService.logout(request.refreshToken());
    }

    record GoogleSignInRequest(@NotBlank @Size(max = 8192) String idToken) {
    }

    record AppleSignInRequest(
            @NotBlank @Size(max = 8192) String idToken,
            @NotBlank @Size(max = 512) String nonce,
            @Size(max = 200) String fullName) {
    }

    record RefreshRequest(@NotBlank @Size(max = 512) String refreshToken) {
    }

    record TokenResponse(
            String tokenType,
            String accessToken,
            Instant accessTokenExpiresAt,
            String refreshToken,
            Instant refreshTokenExpiresAt) {

        static TokenResponse from(TokenPair pair) {
            return new TokenResponse("Bearer", pair.accessToken(), pair.accessTokenExpiresAt(),
                    pair.refreshToken(), pair.refreshTokenExpiresAt());
        }
    }
}
