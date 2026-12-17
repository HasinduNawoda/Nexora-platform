package com.nexora.backend.dto;

import jakarta.validation.constraints.NotBlank;

public class DeleteAccountRequest {

    @NotBlank(message = "Current password is required to delete your account")
    private String password;

    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
}
