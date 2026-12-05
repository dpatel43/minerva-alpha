package com.minerva.alpha.common.event;

import java.util.UUID;

/**
 * Published (synchronously, inside the registration transaction) when a new user account is created.
 */
public record UserRegisteredEvent(UUID userId) {
}
