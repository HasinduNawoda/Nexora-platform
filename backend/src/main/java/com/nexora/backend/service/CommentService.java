package com.nexora.backend.service;

import com.nexora.backend.dto.CommentResponse;
import com.nexora.backend.dto.CommentsPageResponse;
import com.nexora.backend.entity.Article;
import com.nexora.backend.entity.ArticleComment;
import com.nexora.backend.entity.ArticleStatus;
import com.nexora.backend.entity.InteractionType;
import com.nexora.backend.entity.ReaderUser;
import com.nexora.backend.entity.UserArticleInteraction;
import com.nexora.backend.repository.ArticleCommentRepository;
import com.nexora.backend.repository.ArticleRepository;
import com.nexora.backend.repository.ReaderUserRepository;
import com.nexora.backend.repository.UserArticleInteractionRepository;
import com.nexora.backend.security.SecurityRoles;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
public class CommentService {

    private static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_COMMENT_LENGTH = 1000;
    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F]");

    private final ArticleRepository articleRepository;
    private final ArticleCommentRepository commentRepository;
    private final ReaderUserRepository readerUserRepository;
    private final UserArticleInteractionRepository interactionRepository;

    public CommentService(
            ArticleRepository articleRepository,
            ArticleCommentRepository commentRepository,
            ReaderUserRepository readerUserRepository,
            UserArticleInteractionRepository interactionRepository) {
        this.articleRepository = articleRepository;
        this.commentRepository = commentRepository;
        this.readerUserRepository = readerUserRepository;
        this.interactionRepository = interactionRepository;
    }

    @Transactional(readOnly = true)
    public CommentsPageResponse getComments(String slug, int page, int size, Authentication auth) {
        Article article = resolveVisibleArticle(slug, auth);
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), MAX_PAGE_SIZE);

        Page<ArticleComment> result = commentRepository.findByArticleIdOrderByCreatedAtDesc(
                article.getId(),
                PageRequest.of(safePage, safeSize)
        );

        List<CommentResponse> items = result.getContent().stream()
                .map(c -> toResponse(c, auth))
                .toList();

        return new CommentsPageResponse(
                items,
                result.getNumber(),
                result.getTotalPages(),
                result.getTotalElements()
        );
    }

    @Transactional
    public CommentResponse addComment(String slug, String rawBody, Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized");
        }

        Article article = articleRepository.findBySlugAndStatus(slug, ArticleStatus.PUBLISHED)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Article not found"));

        String sanitizedBody = sanitizeBody(rawBody);
        boolean isAdmin = hasRole(auth, SecurityRoles.ROLE_ADMIN);
        String username = auth.getName();

        ArticleComment comment = new ArticleComment();
        comment.setArticle(article);
        comment.setAuthorUsername(username);
        comment.setAuthorRole(isAdmin ? SecurityRoles.ADMIN : SecurityRoles.USER);
        comment.setBody(sanitizedBody);

        if (!isAdmin) {
            ReaderUser reader = readerUserRepository
                    .findByUsernameNormalized(username.trim().toLowerCase(Locale.ROOT))
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Reader account not found"));
            comment.setReaderUser(reader);

            UserArticleInteraction interaction = new UserArticleInteraction();
            interaction.setUser(reader);
            interaction.setArticle(article);
            interaction.setEventType(InteractionType.COMMENT);
            interactionRepository.save(interaction);
        }

        ArticleComment saved = commentRepository.save(comment);
        long updatedCount = commentRepository.countByArticleId(article.getId());
        article.setCommentCount(updatedCount);
        articleRepository.updateCommentCount(article.getId(), updatedCount);

        return toResponse(saved, auth);
    }

    @Transactional
    public long deleteComment(String slug, Long commentId, Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized");
        }

        Article article = resolveVisibleArticle(slug, auth);
        ArticleComment comment = commentRepository.findByIdAndArticleId(commentId, article.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Comment not found"));

        if (!canUserDelete(comment, auth)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You can only delete your own comments");
        }

        commentRepository.delete(comment);
        long updatedCount = commentRepository.countByArticleId(article.getId());
        article.setCommentCount(updatedCount);
        articleRepository.updateCommentCount(article.getId(), updatedCount);
        return updatedCount;
    }

    private Article resolveVisibleArticle(String slug, Authentication auth) {
        if (hasRole(auth, SecurityRoles.ROLE_ADMIN)) {
            return articleRepository.findBySlug(slug)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Article not found"));
        }
        return articleRepository.findBySlugAndStatus(slug, ArticleStatus.PUBLISHED)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Article not found"));
    }

    private String sanitizeBody(String rawBody) {
        if (rawBody == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Comment cannot be empty");
        }
        String cleaned = CONTROL_CHARS.matcher(rawBody).replaceAll("").trim();
        if (cleaned.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Comment cannot be empty");
        }
        if (cleaned.length() > MAX_COMMENT_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Comment must be under 1000 characters");
        }
        return cleaned;
    }

    private boolean canUserDelete(ArticleComment comment, Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return false;
        }
        if (hasRole(auth, SecurityRoles.ROLE_ADMIN)) {
            return true;
        }
        return SecurityRoles.USER.equals(comment.getAuthorRole())
                && comment.getAuthorUsername() != null
                && comment.getAuthorUsername().equalsIgnoreCase(auth.getName());
    }

    private boolean hasRole(Authentication auth, String authority) {
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return false;
        }
        return auth.getAuthorities().stream()
                .anyMatch(a -> authority.equals(a.getAuthority()));
    }

    private CommentResponse toResponse(ArticleComment comment, Authentication auth) {
        return new CommentResponse(
                comment.getId(),
                comment.getAuthorUsername(),
                comment.getAuthorRole(),
                comment.getBody(),
                comment.getCreatedAt() != null ? comment.getCreatedAt().toString() : null,
                canUserDelete(comment, auth)
        );
    }
}
