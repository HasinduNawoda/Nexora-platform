package com.nexora.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class RegisterRequest {

    @NotBlank(message = "Username is required")
    @Size(min = 3, max = 32, message = "Username must be 3 to 32 characters")
    @Pattern(
            regexp = "^[A-Za-z0-9_.-]+$",
            message = "Username may only contain letters, numbers, dots, underscores, and hyphens"
    )
    private String username;

    @NotBlank(message = "Password is required")
    @Size(min = 8, max = 72, message = "Password must be 8 to 72 characters")
    private String password;

    // Hidden honeypot decoy field for bots
    @Size(max = 200, message = "Invalid request")
    private String website;

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }

    public String getWebsite() { return website; }
    public void setWebsite(String website) { this.website = website; }
}
