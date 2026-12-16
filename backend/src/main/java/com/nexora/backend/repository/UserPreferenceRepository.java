package com.nexora.backend.repository;

import com.nexora.backend.entity.UserPreference;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserPreferenceRepository extends JpaRepository<UserPreference, Long> {
    @EntityGraph(attributePaths = "preferredCategories")
    Optional<UserPreference> findByUserId(Long userId);
}
