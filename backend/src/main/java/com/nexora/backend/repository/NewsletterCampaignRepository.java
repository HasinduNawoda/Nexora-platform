package com.nexora.backend.repository;

import com.nexora.backend.entity.NewsletterCampaign;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface NewsletterCampaignRepository extends JpaRepository<NewsletterCampaign, Long> {
    List<NewsletterCampaign> findTop20ByOrderBySentAtDesc();
}
