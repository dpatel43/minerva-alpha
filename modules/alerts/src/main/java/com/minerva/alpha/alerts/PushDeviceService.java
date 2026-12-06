package com.minerva.alpha.alerts;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.minerva.alpha.common.error.InvalidRequestException;
import com.minerva.alpha.common.event.UserDeletedEvent;

/** The phones that get a user's push notifications. */
@Service
public class PushDeviceService {

    /** Oldest devices beyond this are dropped (old phones, reinstalls). */
    static final int MAX_DEVICES_PER_USER = 10;

    private static final Pattern EXPO_TOKEN = Pattern.compile("Expo(nent)?PushToken\\[[A-Za-z0-9_\\-]{1,200}]");

    private final PushDeviceRepository devices;
    private final Clock clock;

    PushDeviceService(PushDeviceRepository devices, Clock clock) {
        this.devices = devices;
        this.clock = clock;
    }

    /** Registers (or refreshes) a phone for the user. A token registered by another user moves to this one. */
    @Transactional
    public void register(UUID userId, String token, DevicePlatform platform) {
        String checked = checkToken(token);
        if (platform == null) {
            throw new InvalidRequestException("platform is required (IOS or ANDROID)");
        }
        Instant now = clock.instant();
        devices.findByToken(checked).ifPresentOrElse(
                device -> device.seen(userId, platform, now),
                () -> devices.save(new PushDevice(userId, checked, platform, now)));
        devices.flush();
        List<PushDevice> mine = devices.findByUserIdOrderByLastSeenAtDesc(userId);
        if (mine.size() > MAX_DEVICES_PER_USER) {
            devices.deleteAll(mine.subList(MAX_DEVICES_PER_USER, mine.size()));
        }
    }

    /** Signing out on a phone. Unknown tokens are ignored. */
    @Transactional
    public void unregister(UUID userId, String token) {
        devices.deleteForUser(userId, checkToken(token));
    }

    @EventListener
    @Transactional
    public void onUserDeleted(UserDeletedEvent event) {
        devices.deleteAllForUser(event.userId());
    }

    private static String checkToken(String token) {
        String stripped = token == null ? "" : token.strip();
        if (!EXPO_TOKEN.matcher(stripped).matches()) {
            throw new InvalidRequestException("Not an Expo push token");
        }
        return stripped;
    }
}
