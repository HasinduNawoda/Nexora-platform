package com.nexora.backend.repository;

import com.nexora.backend.entity.GmailConnection;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface GmailConnectionRepository extends JpaRepository<GmailConnection, Long> {
    Optional<GmailConnection> findTopByOrderByIdAsc();
}
