package com.minerva.alpha.auth.user;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.minerva.alpha.auth.identity.IdentityProvider;

public interface UserIdentityRepository extends JpaRepository<UserIdentity, UUID> {

    Optional<UserIdentity> findByProviderAndProviderSubject(IdentityProvider provider, String providerSubject);

    List<UserIdentity> findByUserId(UUID userId);

    void deleteByUserId(UUID userId);
}
