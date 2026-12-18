package com.scaleurl.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.scaleurl.entity.Role;
import com.scaleurl.entity.User;

public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    long countByCreatedAtGreaterThanEqual(Instant since);

    long countByRole(Role role);

    List<User> findAllByIdIn(Collection<UUID> ids);

    @Query("""
            SELECT u FROM User u
            WHERE :search IS NULL
               OR lower(u.email) LIKE lower(concat('%', CAST(:search AS string), '%'))
               OR lower(u.name) LIKE lower(concat('%', CAST(:search AS string), '%'))
            """)
    Page<User> search(@Param("search") String search, Pageable pageable);
}
