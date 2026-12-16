package com.example.onboarding.domain;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface OnboardingApplicationRepository extends JpaRepository<OnboardingApplication, UUID> {

    Optional<OnboardingApplication> findByIdAndMerchantId(UUID id, String merchantId);
}
