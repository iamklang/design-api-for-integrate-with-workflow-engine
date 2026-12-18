package com.example.debitcard.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface DebitCardApplicationRepository extends JpaRepository<DebitCardApplication, UUID> {

    @Query("select a.id from DebitCardApplication a where a.expiresAt <= :now and a.status not in "
            + "(com.example.debitcard.domain.ApplicationStatus.CONFIRMED, com.example.debitcard.domain.ApplicationStatus.REJECTED, "
            + "com.example.debitcard.domain.ApplicationStatus.CANCELLED, com.example.debitcard.domain.ApplicationStatus.EXPIRED)")
    List<UUID> findDueForExpiry(Instant now);
}
