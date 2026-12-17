package com.nexora.backend.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

@Service
public class TokenEncryptionService {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final String V2_PREFIX = "v2:";
    private static final int GCM_TAG_LENGTH = 128;
    private static final int IV_LENGTH = 12;
    private static final int MIN_KEY_CHARS = 16;

    @Value("${gmail.token-encryption-key:}")
    private String encryptionKey;

    private String requireConfiguredKey() {
        if (encryptionKey == null || encryptionKey.isBlank() || encryptionKey.trim().length() < MIN_KEY_CHARS) {
            throw new IllegalStateException(
                    "GMAIL_TOKEN_ENCRYPTION_KEY is not configured securely (minimum 16 characters required)."
            );
        }
        return encryptionKey;
    }

    private SecretKeySpec getDerivedKey() {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(requireConfiguredKey().getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(hash, "AES");
        } catch (Exception e) {
            throw new IllegalStateException("Failed to derive AES key", e);
        }
    }

    private SecretKeySpec getLegacyKey() {
        byte[] keyBytes = requireConfiguredKey().getBytes(StandardCharsets.UTF_8);
        byte[] key = new byte[32];
        System.arraycopy(keyBytes, 0, key, 0, Math.min(keyBytes.length, 32));
        return new SecretKeySpec(key, "AES");
    }

    public String encrypt(String plaintext) {
        if (plaintext == null || plaintext.isEmpty()) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            new SecureRandom().nextBytes(iv);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_LENGTH, iv);
            cipher.init(Cipher.ENCRYPT_MODE, getDerivedKey(), spec);

            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));

            byte[] combined = new byte[IV_LENGTH + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, IV_LENGTH);
            System.arraycopy(encrypted, 0, combined, IV_LENGTH, encrypted.length);

            return V2_PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Failed to encrypt token", e);
        }
    }

    public String decrypt(String ciphertext) {
        if (ciphertext == null || ciphertext.isEmpty()) {
            return null;
        }
        try {
            boolean isV2 = ciphertext.startsWith(V2_PREFIX);
            String rawPayload = isV2 ? ciphertext.substring(V2_PREFIX.length()) : ciphertext;
            SecretKeySpec keySpec = isV2 ? getDerivedKey() : getLegacyKey();

            byte[] combined = Base64.getDecoder().decode(rawPayload);
            if (combined.length <= IV_LENGTH) {
                throw new IllegalArgumentException("Invalid encrypted token payload");
            }

            byte[] iv = new byte[IV_LENGTH];
            System.arraycopy(combined, 0, iv, 0, IV_LENGTH);

            byte[] encrypted = new byte[combined.length - IV_LENGTH];
            System.arraycopy(combined, IV_LENGTH, encrypted, 0, encrypted.length);

            Cipher cipher = Cipher.getInstance(ALGORITHM);
            GCMParameterSpec spec = new GCMParameterSpec(GCM_TAG_LENGTH, iv);
            cipher.init(Cipher.DECRYPT_MODE, keySpec, spec);

            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Failed to decrypt token", e);
        }
    }
}
