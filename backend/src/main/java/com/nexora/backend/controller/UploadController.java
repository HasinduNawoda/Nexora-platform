package com.nexora.backend.controller;

import com.nexora.backend.security.MediaValidationUtils;
import com.nexora.backend.service.CloudinaryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/admin/upload")
public class UploadController {

    private static final Logger log = LoggerFactory.getLogger(UploadController.class);
    private static final long MAX_UPLOAD_BYTES = 10L * 1024 * 1024; // 10 MB

    private static final Set<String> ALLOWED_CONTENT_TYPES = Set.of(
            "image/jpeg",
            "image/png",
            "image/webp",
            "image/gif",
            "video/mp4",
            "video/webm",
            "audio/mpeg",
            "audio/wav",
            "audio/ogg",
            "audio/mp4",
            "audio/webm"
    );

    private final CloudinaryService cloudinaryService;

    public UploadController(CloudinaryService cloudinaryService) {
        this.cloudinaryService = cloudinaryService;
    }

    @PostMapping
    public ResponseEntity<?> uploadFile(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "File must not be empty"));
        }
        if (file.getSize() > MAX_UPLOAD_BYTES) {
            return ResponseEntity.badRequest().body(Map.of("error", "File size exceeds 10 MB limit"));
        }

        String contentType = MediaValidationUtils.normalizeMimeType(file.getContentType());
        if (!ALLOWED_CONTENT_TYPES.contains(contentType)) {
            return ResponseEntity.badRequest().body(Map.of("error", "Unsupported file type."));
        }

        if (MediaValidationUtils.hasBlockedExtension(file.getOriginalFilename())) {
            return ResponseEntity.badRequest().body(Map.of("error", "Unsupported file extension."));
        }

        try {
            byte[] bytes = file.getBytes();
            if (!MediaValidationUtils.hasValidMediaSignature(bytes, contentType)) {
                return ResponseEntity.badRequest().body(Map.of("error", "Invalid or spoofed media file content."));
            }
            MultipartFile uploadTarget = file;
            if (contentType.startsWith("image/")) {
                byte[] sanitized = MediaValidationUtils.sanitizeImageForStorage(bytes, contentType);
                if (sanitized == null) {
                    return ResponseEntity.badRequest().body(Map.of("error", "Invalid or spoofed media file content."));
                }
                uploadTarget = new SanitizedImageMultipartFile(file, sanitized, contentType);
            }
            String url = cloudinaryService.uploadFile(uploadTarget);
            return ResponseEntity.ok(Map.of("url", url));
        } catch (IOException e) {
            log.warn("Media upload failed: {}", e.getMessage());
            return ResponseEntity.status(500).body(Map.of("error", "Upload failed. Please try again."));
        }
    }

    private static final class SanitizedImageMultipartFile implements MultipartFile {
        private final String name;
        private final String originalFilename;
        private final String contentType;
        private final byte[] content;

        private SanitizedImageMultipartFile(MultipartFile original, byte[] content, String contentType) {
            this.name = original.getName();
            this.originalFilename = original.getOriginalFilename();
            this.contentType = contentType;
            this.content = content;
        }

        @Override public String getName() { return name; }
        @Override public String getOriginalFilename() { return originalFilename; }
        @Override public String getContentType() { return contentType; }
        @Override public boolean isEmpty() { return content.length == 0; }
        @Override public long getSize() { return content.length; }
        @Override public byte[] getBytes() { return content.clone(); }
        @Override public java.io.InputStream getInputStream() { return new java.io.ByteArrayInputStream(content); }
        @Override public void transferTo(java.io.File dest) throws IOException {
            java.nio.file.Files.write(dest.toPath(), content);
        }
    }
}
