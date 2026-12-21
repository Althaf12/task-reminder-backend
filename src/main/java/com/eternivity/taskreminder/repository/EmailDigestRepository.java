package com.eternivity.taskreminder.repository;

import com.eternivity.taskreminder.model.EmailDigest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Optional;

public interface EmailDigestRepository extends JpaRepository<EmailDigest, Long> {

    Optional<EmailDigest> findByUserIdAndDigestDate(String userId, LocalDate digestDate);
}
