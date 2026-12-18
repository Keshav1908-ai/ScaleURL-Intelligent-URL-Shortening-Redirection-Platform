package com.scaleurl.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.scaleurl.entity.Url;

public interface UrlRepository extends JpaRepository<Url, UUID>, JpaSpecificationExecutor<Url> {

    Optional<Url> findByShortCode(String shortCode);

    boolean existsByShortCode(String shortCode);

    Optional<Url> findByIdAndUserId(UUID id, UUID userId);

    List<Url> findAllByIdInAndUserId(Collection<UUID> ids, UUID userId);

    List<Url> findTop8ByUserIdOrderByCreatedAtDesc(UUID userId);

    @Query("""
            SELECT u FROM Url u
            WHERE u.userId = :userId AND u.active = true
              AND u.expiresAt IS NOT NULL AND u.expiresAt > :from AND u.expiresAt <= :to
            ORDER BY u.expiresAt ASC
            """)
    List<Url> findExpiringBetween(@Param("userId") UUID userId, @Param("from") Instant from,
                                  @Param("to") Instant to);

    @Query("""
            SELECT u FROM Url u
            WHERE u.userId = :userId AND u.active = true
              AND u.expiresAt IS NOT NULL AND u.expiresAt > :from AND u.expiresAt <= :to
            ORDER BY u.expiresAt DESC
            """)
    List<Url> findRecentlyExpired(@Param("userId") UUID userId, @Param("from") Instant from,
                                  @Param("to") Instant to);

    /** Short codes whose expiry passed within the window (used to purge cache entries). */
    @Query("SELECT u.shortCode FROM Url u WHERE u.expiresAt > :from AND u.expiresAt <= :to")
    List<String> findShortCodesExpiredBetween(@Param("from") Instant from, @Param("to") Instant to);

    @Query("SELECT u.shortCode FROM Url u WHERE u.expiresAt IS NOT NULL AND u.expiresAt <= :before")
    List<String> findShortCodesExpiredBefore(@Param("before") Instant before);
}
