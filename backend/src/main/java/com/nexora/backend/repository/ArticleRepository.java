package com.nexora.backend.repository;

import com.nexora.backend.entity.Article;
import com.nexora.backend.entity.ArticleStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ArticleRepository extends JpaRepository<Article, Long> {
    interface SitemapProjection {
        String getSlug();
        LocalDate getDate();
    }
    Optional<Article> findBySlug(String slug);

    Optional<Article> findBySlugAndStatus(String slug, ArticleStatus status);

    Optional<Article> findByIdAndStatus(Long id, ArticleStatus status);

    List<Article> findByIdInAndStatus(Collection<Long> ids, ArticleStatus status);

    List<Article> findByStatus(ArticleStatus status);

    List<Article> findByStatusAndDateGreaterThanEqualOrderByDateDescIdDesc(ArticleStatus status, LocalDate date);

    List<Article> findTop20ByStatusOrderByDateDescIdDesc(ArticleStatus status);

    List<Article> findByTitleContainingIgnoreCaseOrContentContainingIgnoreCase(String title, String content);

    @Query("SELECT a FROM Article a WHERE a.status = :status " +
            "AND (LOWER(a.title) LIKE LOWER(CONCAT('%', :query, '%')) ESCAPE '!' " +
            "OR LOWER(a.content) LIKE LOWER(CONCAT('%', :query, '%')) ESCAPE '!') " +
            "ORDER BY a.date DESC, a.id DESC")
    List<Article> searchByStatusAndQuery(@Param("status") ArticleStatus status, @Param("query") String query, Pageable pageable);

    @Query("SELECT a FROM Article a WHERE " +
            "LOWER(a.title) LIKE LOWER(CONCAT('%', :query, '%')) ESCAPE '!' " +
            "OR LOWER(a.content) LIKE LOWER(CONCAT('%', :query, '%')) ESCAPE '!' " +
            "ORDER BY a.date DESC, a.id DESC")
    List<Article> searchAllByQueryEscaped(@Param("query") String query, Pageable pageable);

    List<Article> findByCategoriesId(Long categoryId);

    List<Article> findTop5ByStatusOrderByDateDescIdDesc(ArticleStatus status);

    @EntityGraph(attributePaths = "categories")
    @Query("SELECT a FROM Article a WHERE a.status = :status ORDER BY a.date DESC, a.id DESC")
    List<Article> findRecentByStatusWithCategories(@Param("status") ArticleStatus status, Pageable pageable);

    @EntityGraph(attributePaths = "categories")
    @Query("SELECT a FROM Article a WHERE a.id IN :ids AND a.status = :status")
    List<Article> findByIdInAndStatusWithCategories(@Param("ids") Collection<Long> ids, @Param("status") ArticleStatus status);

    @Modifying
    @Query("UPDATE Article a SET a.commentCount = :count WHERE a.id = :id")
    int updateCommentCount(@Param("id") Long id, @Param("count") long count);

    @Modifying
    @Query("UPDATE Article a SET a.views = COALESCE(a.views, 0) + 1 WHERE a.id = :id")
    int incrementViews(@Param("id") Long id);

    @Query("SELECT a.slug AS slug, a.date AS date FROM Article a WHERE a.status = :status ORDER BY a.date DESC, a.id DESC")
    List<SitemapProjection> findPublishedSitemapEntries(@Param("status") ArticleStatus status);

    /**
     * Indexed PostgreSQL full-text search using the article.search_vector tsvector column + GIN index.
     */
    @Query(value = "SELECT * FROM article a " +
            "WHERE a.status = :status " +
            "AND a.id <> :excludeId " +
            "AND a.search_vector @@ to_tsquery('english', :tsQuery) " +
            "ORDER BY ts_rank(a.search_vector, to_tsquery('english', :tsQuery)) DESC, a.date DESC, a.id DESC " +
            "LIMIT :limit",
            nativeQuery = true)
    List<Article> searchPublishedByKeywords(@Param("status") String status,
                                            @Param("excludeId") long excludeId,
                                            @Param("tsQuery") String tsQuery,
                                            @Param("limit") int limit);
}
