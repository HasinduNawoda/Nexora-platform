package com.nexora.backend.repository;

import com.nexora.backend.entity.NewsletterSentArticle;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface NewsletterSentArticleRepository extends JpaRepository<NewsletterSentArticle, Long> {
    boolean existsByArticleId(Long articleId);

    @Query("SELECT s.articleId FROM NewsletterSentArticle s")
    List<Long> findAllSentArticleIds();
}
