package com.nexora.backend.dto;

import java.util.List;

public record AdminUsersPageResponse(
        List<AdminUserSummaryResponse> items,
        int page,
        int totalPages,
        long totalElements
) {
}
