package com.reference.rest.infrastructure.adapter.out.persistence.repository;

import com.reference.rest.infrastructure.adapter.out.persistence.entity.PasswordResetTokenEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface PasswordResetTokenJpaRepository
    extends JpaRepository<PasswordResetTokenEntity, UUID> {

    Optional<PasswordResetTokenEntity> findByToken(String token);

    @Modifying @Transactional
    @Query("UPDATE PasswordResetTokenEntity t SET t.used = true WHERE t.user.id = :userId")
    void invalidateAllForUser(UUID userId);

    @Modifying @Transactional
    @Query("DELETE FROM PasswordResetTokenEntity t WHERE t.expiresAt < :now OR t.used = true")
    int deleteExpired(Instant now);
}
