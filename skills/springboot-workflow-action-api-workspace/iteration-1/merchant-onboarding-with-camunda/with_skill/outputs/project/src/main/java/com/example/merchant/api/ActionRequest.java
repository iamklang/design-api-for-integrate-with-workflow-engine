package com.example.merchant.api;

import jakarta.validation.constraints.NotBlank;
import tools.jackson.databind.JsonNode;

/**
 * First phase of Option B: only the envelope is typed. "data" stays a JsonNode until the action is known.
 * Example: {"action":"SUBMIT_BANK_ACCOUNT","data":{"bankCode":"004","accountNumber":"1234567890"}}
 */
public record ActionRequest(@NotBlank String action, JsonNode data) {
}
