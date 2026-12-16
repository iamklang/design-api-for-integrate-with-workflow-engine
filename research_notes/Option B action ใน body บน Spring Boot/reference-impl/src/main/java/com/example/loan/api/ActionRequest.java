package com.example.loan.api;

import jakarta.validation.constraints.NotBlank;
import tools.jackson.databind.JsonNode;

/**
 * First phase of Option B: only the envelope is typed. "data" stays a JsonNode until the action is known.
 * Example: {"action":"SUBMIT_INCOME","data":{"monthlyIncome":55000,"employerName":"ACME"}}
 */
public record ActionRequest(@NotBlank String action, JsonNode data) {
}
