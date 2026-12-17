package com.nexora.backend.security;

import java.util.Locale;
import java.util.Set;

/**
 * Shared file validation utilities for uploaded images and media assets.
 */
public final class MediaValidationUtils {

    private static final Set<String> BLOCKED_EXTENSIONS = Set.of(
            ".svg", ".html", ".htm", ".xhtml", ".js", ".mjs", ".jsp", ".php", ".exe", ".sh", ".bat"
    );

    private MediaValidationUtils() {
    }

    public static String normalizeMimeType(String raw) {
        if (raw == null) {
            return "";
        }
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "image/jpg" -> "image/jpeg";
            case "audio/mp3" -> "audio/mpeg";
            case "audio/x-wav" -> "audio/wav";
            default -> lower;
        };
    }

    public static boolean hasBlockedExtension(String filename) {
        if (filename == null) {
            return false;
        }
        String lower = filename.trim().toLowerCase(Locale.ROOT);
        for (String blocked : BLOCKED_EXTENSIONS) {
            if (lower.endsWith(blocked)) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasValidImageSignature(byte[] bytes, String mimeType) {
        if (bytes == null || bytes.length < 4) {
            return false;
        }
        return switch (mimeType) {
            case "image/png" -> bytes.length >= 8
                    && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50
                    && bytes[2] == 0x4E && bytes[3] == 0x47;
            case "image/jpeg" -> (bytes[0] & 0xFF) == 0xFF
                    && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF;
            case "image/gif" -> bytes.length >= 6
                    && bytes[0] == 'G' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == '8';
            case "image/webp" -> bytes.length >= 12
                    && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                    && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P';
            default -> false;
        };
    }

    public static boolean hasValidMediaSignature(byte[] bytes, String mimeType) {
        if (bytes == null || bytes.length < 4) {
            return false;
        }
        if (mimeType.startsWith("image/")) {
            return hasValidImageSignature(bytes, mimeType);
        }
        return switch (mimeType) {
            case "video/mp4", "audio/mp4" -> bytes.length >= 8
                    && bytes[4] == 'f' && bytes[5] == 't' && bytes[6] == 'y' && bytes[7] == 'p';
            case "video/webm", "audio/webm" -> (bytes[0] & 0xFF) == 0x1A
                    && (bytes[1] & 0xFF) == 0x45 && (bytes[2] & 0xFF) == 0xDF && (bytes[3] & 0xFF) == 0xA3;
            case "audio/mpeg" -> (bytes[0] == 'I' && bytes[1] == 'D' && bytes[2] == '3')
                    || ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xE0) == 0xE0);
            case "audio/wav" -> bytes.length >= 12
                    && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                    && bytes[8] == 'W' && bytes[9] == 'A' && bytes[10] == 'V' && bytes[11] == 'E';
            case "audio/ogg" -> bytes[0] == 'O' && bytes[1] == 'g' && bytes[2] == 'g' && bytes[3] == 'S';
            default -> false;
        };
    }
}
