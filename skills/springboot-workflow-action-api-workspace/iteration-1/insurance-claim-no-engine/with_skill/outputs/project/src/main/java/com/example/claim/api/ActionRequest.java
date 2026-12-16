package com.example.claim.api;

import jakarta.validation.constraints.NotBlank;
import tools.jackson.databind.JsonNode;

/**
 * First phase of Option B: only the envelope is typed. "data" stays a JsonNode until the action is known.
 * Example: {"action":"APPROVE","data":{"approvedAmount":12000}}
 */
public record ActionRequest(@NotBlank String action, JsonNode data) {
}
