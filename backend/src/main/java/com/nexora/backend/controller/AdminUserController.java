package com.nexora.backend.controller;

import com.nexora.backend.dto.AdminUserSummaryResponse;
import com.nexora.backend.dto.AdminUsersPageResponse;
import com.nexora.backend.entity.NewsletterSubscriber;
import com.nexora.backend.entity.ReaderUser;
import com.nexora.backend.repository.NewsletterSubscriberRepository;
import com.nexora.backend.repository.ReaderUserRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

    private final ReaderUserRepository readerUserRepository;
    private final NewsletterSubscriberRepository subscriberRepository;

    public AdminUserController(ReaderUserRepository readerUserRepository) {
        this(readerUserRepository, null);
    }

    @Autowired
    public AdminUserController(
            ReaderUserRepository readerUserRepository,
            ObjectProvider<NewsletterSubscriberRepository> subscriberRepositoryProvider) {
        this.readerUserRepository = readerUserRepository;
        this.subscriberRepository = subscriberRepositoryProvider != null
                ? subscriberRepositoryProvider.getIfAvailable()
                : null;
    }

    @GetMapping
    public ResponseEntity<AdminUsersPageResponse> listUsers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String q) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(100, Math.max(1, size));
        Pageable pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));

        String trimmedQuery = q == null ? "" : q.trim();
        Page<ReaderUser> usersPage = trimmedQuery.isEmpty()
                ? readerUserRepository.findAll(pageable)
                : readerUserRepository.findByUsernameContainingIgnoreCaseOrEmailContainingIgnoreCase(
                        trimmedQuery, trimmedQuery, pageable);

        List<ReaderUser> users = usersPage.getContent();
        Set<Long> followedUserIds = new HashSet<>();
        Set<String> followedEmails = new HashSet<>();

        if (subscriberRepository != null && !users.isEmpty()) {
            List<Long> ids = users.stream().map(ReaderUser::getId).filter(Objects::nonNull).toList();
            if (!ids.isEmpty()) {
                for (NewsletterSubscriber sub : subscriberRepository.findByReaderUserIdInAndSubscribedTrue(ids)) {
                    if (sub.getReaderUser() != null && sub.getReaderUser().getId() != null) {
                        followedUserIds.add(sub.getReaderUser().getId());
                    }
                    if (sub.getEmailNormalized() != null) {
                        followedEmails.add(sub.getEmailNormalized());
                    }
                }
            }
            List<String> emails = users.stream()
                    .map(ReaderUser::getEmail)
                    .filter(e -> e != null && !e.isBlank())
                    .map(e -> e.trim().toLowerCase(Locale.ROOT))
                    .distinct()
                    .toList();
            if (!emails.isEmpty()) {
                for (NewsletterSubscriber sub : subscriberRepository.findByEmailNormalizedInAndSubscribedTrue(emails)) {
                    if (sub.getEmailNormalized() != null) {
                        followedEmails.add(sub.getEmailNormalized());
                    }
                }
            }
        }

        List<AdminUserSummaryResponse> items = users.stream()
                .map(user -> {
                    String avatar = user.getAvatarUrl();
                    // Omit large inline base64 data: avatars from bulk admin tables to avoid tens-of-MB payloads.
                    String safeListAvatar = (avatar != null && avatar.startsWith("data:")) ? null : avatar;
                    String emailNorm = user.getEmail() != null
                            ? user.getEmail().trim().toLowerCase(Locale.ROOT)
                            : null;
                    boolean followed = (user.getId() != null && followedUserIds.contains(user.getId()))
                            || (emailNorm != null && followedEmails.contains(emailNorm));
                    return new AdminUserSummaryResponse(
                            user.getId(),
                            user.getUsername(),
                            user.getEmail(),
                            safeListAvatar,
                            followed,
                            user.getCreatedAt() != null ? user.getCreatedAt().toString() : null,
                            user.getLastLoginAt() != null ? user.getLastLoginAt().toString() : null
                    );
                })
                .toList();

        return ResponseEntity.ok(new AdminUsersPageResponse(
                items,
                usersPage.getNumber(),
                usersPage.getTotalPages(),
                usersPage.getTotalElements()
        ));
    }
}
