package com.nexora.backend.repository;

import com.nexora.backend.entity.ArticleComment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ArticleCommentRepository extends JpaRepository<ArticleComment, Long> {
    Page<ArticleComment> findByArticleIdOrderByCreatedAtDesc(Long articleId, Pageable pageable);

    Optional<ArticleComment> findByIdAndArticleId(Long id, Long articleId);

    long countByArticleId(Long articleId);
}
