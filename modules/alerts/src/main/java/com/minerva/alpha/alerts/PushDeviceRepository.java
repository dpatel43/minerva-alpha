package com.minerva.alpha.alerts;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface PushDeviceRepository extends JpaRepository<PushDevice, UUID> {

    Optional<PushDevice> findByToken(String token);

    List<PushDevice> findByUserIdOrderByLastSeenAtDesc(UUID userId);

    List<PushDevice> findByUserIdIn(Collection<UUID> userIds);

    @Modifying
    @Query("delete from PushDevice d where d.userId = :userId and d.token = :token")
    int deleteForUser(UUID userId, String token);

    @Modifying
    @Query("delete from PushDevice d where d.token in :tokens")
    int deleteTokens(Collection<String> tokens);

    @Modifying
    @Query("delete from PushDevice d where d.userId = :userId")
    int deleteAllForUser(UUID userId);
}
