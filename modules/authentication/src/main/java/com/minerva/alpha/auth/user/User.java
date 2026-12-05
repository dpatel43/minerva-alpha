package com.minerva.alpha.auth.user;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;

@Entity
@Table(name = "users")
public class User {

    public static final String ROLE_USER = "USER";

    public enum Status {
        ACTIVE,
        DELETED
    }

    @Id
    private UUID id;

    /** Lower-cased, provider-verified email; null if none. */
    @Column(name = "email")
    private String email;

    @Column(name = "display_name")
    private String displayName;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false)
    private Status status;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "user_roles", joinColumns = @JoinColumn(name = "user_id"))
    @Column(name = "role")
    private Set<String> roles = new HashSet<>();

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    protected User() {
    }

    public static User create(String verifiedEmail, String displayName, Instant now) {
        User u = new User();
        u.id = UUID.randomUUID();
        u.email = verifiedEmail;
        u.displayName = displayName;
        u.status = Status.ACTIVE;
        u.roles.add(ROLE_USER);
        u.createdAt = now;
        u.updatedAt = now;
        return u;
    }

    /** Soft-deletes the account and scrubs personal data. */
    public void markDeleted(Instant now) {
        this.status = Status.DELETED;
        this.email = null;
        this.displayName = null;
        this.deletedAt = now;
        this.updatedAt = now;
    }

    public boolean isActive() {
        return status == Status.ACTIVE;
    }

    public UUID getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getDisplayName() {
        return displayName;
    }

    public Status getStatus() {
        return status;
    }

    public Set<String> getRoles() {
        return Set.copyOf(roles);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
