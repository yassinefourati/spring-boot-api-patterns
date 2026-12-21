package com.reference.rest.infrastructure.adapter.out.persistence.repository;

import com.reference.rest.infrastructure.adapter.out.persistence.entity.UserEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserJpaRepository extends JpaRepository<UserEntity, UUID> {

    Optional<UserEntity> findByUsername(String username);
    Optional<UserEntity> findByEmail(String email);
    boolean existsByUsername(String username);
    boolean existsByEmail(String email);

    Page<UserEntity> findByActiveTrue(Pageable pageable);

    @Modifying @Transactional
    @Query("UPDATE UserEntity u SET u.lastLoginAt = :loginTime, u.lastLoginIp = :ip WHERE u.id = :userId")
    void updateLastLogin(UUID userId, Instant loginTime, String ip);

    @Query("SELECT u FROM UserEntity u WHERE (:q IS NULL OR LOWER(u.username) LIKE LOWER(CONCAT(:q, '%')) OR LOWER(u.email) = LOWER(:q))")
    Page<UserEntity> search(String q, Pageable pageable);

    @Modifying @Transactional
    @Query("UPDATE UserEntity u SET u.loginAttempts = u.loginAttempts + 1 WHERE u.id = :userId")
    void incrementLoginAttempts(UUID userId);

    @Modifying @Transactional
    @Query("UPDATE UserEntity u SET u.loginAttempts = 0, u.lockedUntil = null WHERE u.id = :userId")
    void resetLoginAttempts(UUID userId);

    @Modifying @Transactional
    @Query("UPDATE UserEntity u SET u.lockedUntil = :until WHERE u.id = :userId")
    void lockAccount(UUID userId, Instant until);

    @Modifying @Transactional
    @Query("UPDATE UserEntity u SET u.verified = true WHERE u.id = :userId")
    void markEmailVerified(UUID userId);

    @Modifying @Transactional
    @Query("UPDATE UserEntity u SET u.passwordHash = :hash, u.loginAttempts = 0, u.lockedUntil = null WHERE u.id = :userId")
    void updatePassword(UUID userId, String hash);
}
