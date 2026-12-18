package com.scaleurl.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.scaleurl.entity.RefreshToken;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByTokenHash(String tokenHash);

    /** Compare-and-set revocation: only one concurrent caller can win the rotation. */
    @Modifying
    @Query("""
            UPDATE RefreshToken t SET t.revokedAt = :now, t.revokeReason = :reason
            WHERE t.id = :id AND t.revokedAt IS NULL
            """)
    int revokeIfActive(@Param("id") UUID id, @Param("now") Instant now, @Param("reason") String reason);

    @Modifying
    @Query("""
            UPDATE RefreshToken t SET t.revokedAt = :now, t.revokeReason = :reason
            WHERE t.familyId = :familyId AND t.revokedAt IS NULL
            """)
    int revokeFamily(@Param("familyId") UUID familyId, @Param("now") Instant now, @Param("reason") String reason);

    @Modifying
    @Query("""
            UPDATE RefreshToken t SET t.revokedAt = :now, t.revokeReason = :reason
            WHERE t.userId = :userId AND t.revokedAt IS NULL
            """)
    int revokeAllForUser(@Param("userId") UUID userId, @Param("now") Instant now, @Param("reason") String reason);

    @Modifying
    @Query("""
            UPDATE RefreshToken t SET t.revokedAt = :now, t.revokeReason = :reason
            WHERE t.userId = :userId AND t.revokedAt IS NULL AND t.familyId <> :keepFamily
            """)
    int revokeOtherSessions(@Param("userId") UUID userId, @Param("keepFamily") UUID keepFamily,
                            @Param("now") Instant now, @Param("reason") String reason);

    @Query("""
            SELECT t FROM RefreshToken t
            WHERE t.userId = :userId AND t.revokedAt IS NULL AND t.expiresAt > :now
            ORDER BY t.createdAt DESC
            """)
    List<RefreshToken> findActiveSessions(@Param("userId") UUID userId, @Param("now") Instant now);

    @Query("SELECT count(DISTINCT t.familyId) FROM RefreshToken t WHERE t.revokedAt IS NULL AND t.expiresAt > :now")
    long countActiveSessions(@Param("now") Instant now);

    @Modifying
    @Query("DELETE FROM RefreshToken t WHERE t.expiresAt < :before OR (t.revokedAt IS NOT NULL AND t.revokedAt < :before)")
    int deleteStale(@Param("before") Instant before);
}
