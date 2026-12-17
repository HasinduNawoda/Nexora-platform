package com.nexora.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class CreateCommentRequest {

    @NotBlank(message = "Comment cannot be empty")
    @Size(min = 1, max = 1000, message = "Comment must be under 1000 characters")
    private String body;

    public String getBody() { return body; }
    public void setBody(String body) { this.body = body; }
}
