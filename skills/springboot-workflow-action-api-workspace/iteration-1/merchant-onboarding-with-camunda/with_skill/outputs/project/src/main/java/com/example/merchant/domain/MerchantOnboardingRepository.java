package com.example.merchant.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface MerchantOnboardingRepository extends JpaRepository<MerchantOnboarding, UUID> {
}
