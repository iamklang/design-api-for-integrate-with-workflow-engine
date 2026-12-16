package com.example.loan.domain;

import java.util.UUID;

public record LoanApplicationOpened(UUID applicationId, String applicantId) {
}
