package com.nexora.backend.repository;

import com.nexora.backend.entity.ArticleComment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ArticleCommentRepository extends JpaRepository<ArticleComment, Long> {
    Page<ArticleComment> findByArticleIdOrderByCreatedAtDesc(Long articleId, Pageable pageable);

    Page<ArticleComment> findByArticleIdAndParentCommentIsNullOrderByCreatedAtDesc(Long articleId, Pageable pageable);

    List<ArticleComment> findByParentCommentIdInOrderByCreatedAtAsc(Collection<Long> parentIds);

    List<ArticleComment> findByParentCommentIdInOrderByCreatedAtAsc(Collection<Long> parentIds, Pageable pageable);

    @Modifying
    @Query("DELETE FROM ArticleComment c WHERE c.parentComment.id = :parentId")
    void deleteByParentCommentId(@Param("parentId") Long parentId);

    @Modifying
    @Query("DELETE FROM ArticleComment c WHERE c.parentComment.id IN :parentIds")
    void deleteByParentCommentIdIn(@Param("parentIds") Collection<Long> parentIds);

    Optional<ArticleComment> findByIdAndArticleId(Long id, Long articleId);

    long countByArticleId(Long articleId);

    @EntityGraph(attributePaths = {"article"})
    @Query("SELECT c FROM ArticleComment c " +
            "WHERE c.readerUser.id = :userId AND c.article.status = com.nexora.backend.entity.ArticleStatus.PUBLISHED " +
            "ORDER BY c.createdAt DESC")
    Page<ArticleComment> findPublishedByReaderUserId(@Param("userId") Long userId, Pageable pageable);

    @EntityGraph(attributePaths = {"article"})
    List<ArticleComment> findByReaderUserId(Long userId);
}
