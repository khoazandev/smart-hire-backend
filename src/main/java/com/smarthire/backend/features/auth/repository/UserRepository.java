package com.smarthire.backend.features.auth.repository;

import com.smarthire.backend.features.auth.entity.User;
import com.smarthire.backend.shared.enums.Role;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    Optional<User> findByGithubId(String githubId);

    long countByRole(Role role);

    long countByIsActive(Boolean isActive);

    @Query("""
            SELECT u FROM User u
            WHERE (:keywordPattern IS NULL
                   OR LOWER(u.email) LIKE :keywordPattern
                   OR LOWER(u.fullName) LIKE :keywordPattern)
              AND (:role IS NULL OR u.role = :role)
              AND (:active IS NULL OR u.isActive = :active)
            """)
    Page<User> searchAdminUsers(
            @Param("keywordPattern") String keywordPattern,
            @Param("role") Role role,
            @Param("active") Boolean active,
            Pageable pageable);
}
