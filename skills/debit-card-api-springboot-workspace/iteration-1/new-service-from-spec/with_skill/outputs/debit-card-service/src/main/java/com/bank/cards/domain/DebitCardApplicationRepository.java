package com.bank.cards.domain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface DebitCardApplicationRepository extends JpaRepository<DebitCardApplication, UUID> {

    @Query("select a.id from DebitCardApplication a where a.expiresAt <= :now and a.status not in "
            + "(com.bank.cards.domain.ApplicationStatus.CONFIRMED, com.bank.cards.domain.ApplicationStatus.REJECTED, "
            + "com.bank.cards.domain.ApplicationStatus.CANCELLED, com.bank.cards.domain.ApplicationStatus.EXPIRED)")
    List<UUID> findDueForExpiry(Instant now);
}
