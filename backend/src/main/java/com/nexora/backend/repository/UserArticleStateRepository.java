package com.nexora.backend.repository;

import com.nexora.backend.entity.UserArticleState;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface UserArticleStateRepository extends JpaRepository<UserArticleState, Long> {
    Optional<UserArticleState> findByUserIdAndArticleId(Long userId, Long articleId);

    @Query("SELECT s.article.id FROM UserArticleState s WHERE s.user.id = :userId AND (s.dismissed = true OR s.completed = true)")
    List<Long> findExcludedArticleIdsByUserId(@Param("userId") Long userId);

    @EntityGraph(attributePaths = {"article", "article.categories"})
    @Query("SELECT s FROM UserArticleState s " +
            "WHERE s.user.id = :userId AND s.bookmarked = true AND s.article.status = com.nexora.backend.entity.ArticleStatus.PUBLISHED " +
            "ORDER BY s.updatedAt DESC")
    Page<UserArticleState> findPublishedBookmarksByUserId(@Param("userId") Long userId, Pageable pageable);

    @EntityGraph(attributePaths = {"article", "article.categories"})
    @Query("SELECT s FROM UserArticleState s " +
            "WHERE s.user.id = :userId AND s.liked = true AND s.article.status = com.nexora.backend.entity.ArticleStatus.PUBLISHED " +
            "ORDER BY s.updatedAt DESC")
    Page<UserArticleState> findPublishedLikesByUserId(@Param("userId") Long userId, Pageable pageable);

    long countByUserIdAndDismissedTrue(Long userId);

    @Modifying
    @Query("UPDATE UserArticleState s SET s.dismissed = false WHERE s.user.id = :userId AND s.dismissed = true")
    int clearDismissedByUserId(@Param("userId") Long userId);

    @Modifying
    @Query("DELETE FROM UserArticleState s WHERE s.user.id = :userId")
    void deleteByUserId(@Param("userId") Long userId);
}
