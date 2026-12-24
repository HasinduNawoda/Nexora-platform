package com.nexora.backend.repository;

import com.nexora.backend.entity.ReaderUser;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ReaderUserRepository extends JpaRepository<ReaderUser, Long> {
    Optional<ReaderUser> findByUsernameNormalized(String usernameNormalized);

    boolean existsByUsernameNormalized(String usernameNormalized);

    Optional<ReaderUser> findByEmailIgnoreCase(String email);

    Page<ReaderUser> findByUsernameContainingIgnoreCaseOrEmailContainingIgnoreCase(
            String username,
            String email,
            Pageable pageable
    );
}

