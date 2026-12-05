package com.minerva.alpha.common.event;

import java.util.UUID;

/**
 * Published (synchronously, inside the deletion transaction) when a user deletes their account.
 */
public record UserDeletedEvent(UUID userId) {
}
