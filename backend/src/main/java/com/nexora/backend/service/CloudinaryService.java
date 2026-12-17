package com.nexora.backend.service;

import com.cloudinary.Cloudinary;
import com.cloudinary.utils.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.Map;

@Service
public class CloudinaryService {

    private final Cloudinary cloudinary;

    public CloudinaryService(Cloudinary cloudinary) {
        this.cloudinary = cloudinary;
    }

    private static final String[] ALLOWED_FORMATS = {
            "jpg", "jpeg", "png", "webp", "gif", "mp4", "webm", "mp3", "wav", "ogg", "m4a"
    };

    public String uploadFile(MultipartFile file) throws IOException {
        Map uploadResult = cloudinary.uploader().upload(
                file.getBytes(),
                ObjectUtils.asMap(
                        "resource_type", "auto",
                        "allowed_formats", ALLOWED_FORMATS
                )
        );
        return (String) uploadResult.get("secure_url");
    }
}