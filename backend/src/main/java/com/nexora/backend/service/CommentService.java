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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class CommentService {

    private static final int MAX_PAGE_SIZE = 50;
    private static final int MAX_REPLIES_PER_PAGE = 250;
    private static final int MAX_REPLIES_PER_PARENT = 50;
    private static final int MAX_COMMENT_LENGTH = 1000;
    private static final String PUBLIC_ADMIN_DISPLAY_NAME = "admin";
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

        Page<ArticleComment> result = commentRepository.findByArticleIdAndParentCommentIsNullOrderByCreatedAtDesc(
                article.getId(),
                PageRequest.of(safePage, safeSize)
        );

        List<ArticleComment> parents = result.getContent();
        Map<Long, List<CommentResponse>> repliesByParentId = loadRepliesByParent(parents, auth);

        List<CommentResponse> items = parents.stream()
                .map(c -> toResponse(c, auth, repliesByParentId.getOrDefault(c.getId(), List.of())))
                .toList();

        long totalComments = commentRepository.countByArticleId(article.getId());
        if (totalComments == 0 && !items.isEmpty()) {
            totalComments = result.getTotalElements();
        }

        return new CommentsPageResponse(
                items,
                result.getNumber(),
                result.getTotalPages(),
                result.getTotalElements(),
                totalComments
        );
    }

    public CommentResponse addComment(String slug, String rawBody, Authentication auth) {
        return addComment(slug, rawBody, null, auth);
    }

    @Transactional
    public CommentResponse addComment(String slug, String rawBody, Long parentId, Authentication auth) {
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
        // Never persist or leak the secret admin login username publicly on comments.
        comment.setAuthorUsername(isAdmin ? PUBLIC_ADMIN_DISPLAY_NAME : username);
        comment.setAuthorRole(isAdmin ? SecurityRoles.ADMIN : SecurityRoles.USER);
        comment.setBody(sanitizedBody);

        if (parentId != null) {
            if (parentId <= 0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid parent comment");
            }
            ArticleComment target = commentRepository.findByIdAndArticleId(parentId, article.getId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Parent comment not found"));
            // Flatten replies deeper than 1 level to the root thread while preserving @replyToUsername.
            ArticleComment rootParent = target.getParentComment() != null ? target.getParentComment() : target;
            comment.setParentComment(rootParent);
            String targetPublicName = SecurityRoles.ADMIN.equals(target.getAuthorRole())
                    ? PUBLIC_ADMIN_DISPLAY_NAME
                    : target.getAuthorUsername();
            comment.setReplyToUsername(targetPublicName);
        }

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

        return toResponse(saved, auth, List.of());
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

        if (comment.getParentComment() == null && comment.getId() != null) {
            commentRepository.deleteByParentCommentId(comment.getId());
        }
        commentRepository.delete(comment);

        long updatedCount = commentRepository.countByArticleId(article.getId());
        article.setCommentCount(updatedCount);
        articleRepository.updateCommentCount(article.getId(), updatedCount);
        return updatedCount;
    }

    private Map<Long, List<CommentResponse>> loadRepliesByParent(List<ArticleComment> parents, Authentication auth) {
        if (parents == null || parents.isEmpty()) {
            return Map.of();
        }
        List<Long> parentIds = parents.stream()
                .map(ArticleComment::getId)
                .filter(id -> id != null)
                .toList();
        if (parentIds.isEmpty()) {
            return Map.of();
        }

        List<ArticleComment> replies = commentRepository.findByParentCommentIdInOrderByCreatedAtAsc(
                parentIds, PageRequest.of(0, MAX_REPLIES_PER_PAGE));
        Map<Long, List<CommentResponse>> grouped = new LinkedHashMap<>();
        for (ArticleComment reply : replies) {
            if (reply.getParentComment() == null || reply.getParentComment().getId() == null) {
                continue;
            }
            Long rootId = reply.getParentComment().getId();
            List<CommentResponse> bucket = grouped.computeIfAbsent(rootId, k -> new ArrayList<>());
            if (bucket.size() < MAX_REPLIES_PER_PARENT) {
                bucket.add(toResponse(reply, auth, List.of()));
            }
        }
        return grouped;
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

    private CommentResponse toResponse(ArticleComment comment, Authentication auth, List<CommentResponse> replies) {
        Long parentId = comment.getParentComment() != null ? comment.getParentComment().getId() : null;
        String publicAuthorUsername = SecurityRoles.ADMIN.equals(comment.getAuthorRole())
                ? PUBLIC_ADMIN_DISPLAY_NAME
                : comment.getAuthorUsername();
        String publicReplyToUsername = (comment.getParentComment() != null
                && SecurityRoles.ADMIN.equals(comment.getParentComment().getAuthorRole())
                && comment.getReplyToUsername() != null
                && comment.getReplyToUsername().equals(comment.getParentComment().getAuthorUsername()))
                ? PUBLIC_ADMIN_DISPLAY_NAME
                : comment.getReplyToUsername();
        return new CommentResponse(
                comment.getId(),
                parentId,
                publicReplyToUsername,
                publicAuthorUsername,
                comment.getAuthorRole(),
                comment.getBody(),
                comment.getCreatedAt() != null ? comment.getCreatedAt().toString() : null,
                canUserDelete(comment, auth),
                replies
        );
    }
}
