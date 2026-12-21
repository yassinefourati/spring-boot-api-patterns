package com.reference.rest.infrastructure.adapter.out.persistence.repository;

import com.reference.rest.infrastructure.adapter.out.persistence.entity.EmailVerificationTokenEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface EmailVerificationTokenJpaRepository
    extends JpaRepository<EmailVerificationTokenEntity, UUID> {

    Optional<EmailVerificationTokenEntity> findByToken(String token);

    @Modifying @Transactional
    @Query("UPDATE EmailVerificationTokenEntity t SET t.used = true WHERE t.user.id = :userId")
    void invalidateAllForUser(UUID userId);

    @Modifying @Transactional
    @Query("DELETE FROM EmailVerificationTokenEntity t WHERE t.expiresAt < :now OR t.used = true")
    int deleteExpired(Instant now);
}
