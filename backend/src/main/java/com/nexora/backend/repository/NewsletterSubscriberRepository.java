package com.nexora.backend.repository;

import com.nexora.backend.entity.NewsletterSubscriber;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface NewsletterSubscriberRepository extends JpaRepository<NewsletterSubscriber, Long> {
    Optional<NewsletterSubscriber> findByEmailNormalized(String emailNormalized);

    Optional<NewsletterSubscriber> findByUnsubscribeToken(String unsubscribeToken);

    Optional<NewsletterSubscriber> findFirstByReaderUserIdOrderByUpdatedAtDesc(Long readerUserId);

    List<NewsletterSubscriber> findBySubscribedTrue();

    List<NewsletterSubscriber> findByReaderUserIdInAndSubscribedTrue(Collection<Long> readerUserIds);

    List<NewsletterSubscriber> findByEmailNormalizedInAndSubscribedTrue(Collection<String> emails);

    Page<NewsletterSubscriber> findByEmailNormalizedContainingIgnoreCase(String query, Pageable pageable);

    long countBySubscribedTrue();

    void deleteByReaderUserId(Long readerUserId);
}
