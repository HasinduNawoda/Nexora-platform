package com.nexora.backend.repository;

import com.nexora.backend.entity.InteractionType;
import com.nexora.backend.entity.UserArticleInteraction;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface UserArticleInteractionRepository extends JpaRepository<UserArticleInteraction, Long> {
    List<UserArticleInteraction> findTop100ByUserIdOrderByCreatedAtDesc(Long userId);

    @EntityGraph(attributePaths = {"article", "article.categories"})
    @Query("SELECT i FROM UserArticleInteraction i " +
            "WHERE i.user.id = :userId " +
            "AND i.eventType IN :eventTypes " +
            "AND i.article.status = com.nexora.backend.entity.ArticleStatus.PUBLISHED " +
            "ORDER BY i.createdAt DESC")
    List<UserArticleInteraction> findRecentPublishedHistory(
            @Param("userId") Long userId,
            @Param("eventTypes") Collection<InteractionType> eventTypes,
            Pageable pageable
    );

    @Modifying
    @Query("DELETE FROM UserArticleInteraction i WHERE i.user.id = :userId")
    void deleteByUserId(@Param("userId") Long userId);
}
