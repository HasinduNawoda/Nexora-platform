package com.nexora.backend.repository;

import com.nexora.backend.entity.NewsletterSettings;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NewsletterSettingsRepository extends JpaRepository<NewsletterSettings, Long> {
}
