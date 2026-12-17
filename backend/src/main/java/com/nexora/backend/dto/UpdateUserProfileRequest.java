package com.nexora.backend.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

public class UpdateUserProfileRequest {

    @Email(message = "Please enter a valid email address")
    @Size(max = 120, message = "Email must be 120 characters or fewer")
    private String email;

    private boolean removeAvatar;

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public boolean isRemoveAvatar() { return removeAvatar; }
    public void setRemoveAvatar(boolean removeAvatar) { this.removeAvatar = removeAvatar; }
}
