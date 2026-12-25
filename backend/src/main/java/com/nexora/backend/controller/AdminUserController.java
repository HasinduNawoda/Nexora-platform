package com.nexora.backend.controller;

import com.nexora.backend.dto.AdminUserSummaryResponse;
import com.nexora.backend.dto.AdminUsersPageResponse;
import com.nexora.backend.entity.ReaderUser;
import com.nexora.backend.repository.ReaderUserRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

    private final ReaderUserRepository readerUserRepository;

    public AdminUserController(ReaderUserRepository readerUserRepository) {
        this.readerUserRepository = readerUserRepository;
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

        List<AdminUserSummaryResponse> items = usersPage.getContent().stream()
                .map(user -> {
                    String avatar = user.getAvatarUrl();
                    // Omit large inline base64 data: avatars from bulk admin tables to avoid tens-of-MB payloads.
                    String safeListAvatar = (avatar != null && avatar.startsWith("data:")) ? null : avatar;
                    return new AdminUserSummaryResponse(
                            user.getId(),
                            user.getUsername(),
                            user.getEmail(),
                            safeListAvatar,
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
