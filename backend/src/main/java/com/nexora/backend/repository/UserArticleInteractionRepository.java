package com.nexora.backend.repository;

import com.nexora.backend.entity.UserArticleInteraction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface UserArticleInteractionRepository extends JpaRepository<UserArticleInteraction, Long> {
    List<UserArticleInteraction> findTop100ByUserIdOrderByCreatedAtDesc(Long userId);
}
