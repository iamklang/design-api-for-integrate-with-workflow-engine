package com.example.debitcard.api;

import com.example.debitcard.application.DebitCardApplicationService;
import com.example.debitcard.application.DebitCardApplicationService.ActionRequest;
import com.example.debitcard.application.DebitCardApplicationService.CreateRequest;
import com.example.debitcard.application.DebitCardApplicationService.Outcome;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

/**
 * Thin on purpose: headers are taken as optional strings and validated in the service, in the spec's check
 * order. No class-level @Validated (it would turn header errors into 500s; see the skill's gotchas).
 * Bodies are bound as JsonNode only; the service binds `data` strictly per action.
 */
@RestController
@RequestMapping("/debit-card-applications")
class DebitCardApplicationController {

    private final DebitCardApplicationService service;
    private final ActorResolver actors;
    private final ResponseWriter writer;

    DebitCardApplicationController(DebitCardApplicationService service, ActorResolver actors, ResponseWriter writer) {
        this.service = service;
        this.actors = actors;
        this.writer = writer;
    }

    @PostMapping
    ResponseEntity<String> create(@RequestBody JsonNode body,
                                  @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
                                  JwtAuthenticationToken auth) {
        Outcome o = service.create(new CreateRequest(body, idempotencyKey, actors.resolve(auth)));
        return writer.write(o.response(), o.replayed());
    }

    @GetMapping("/{applicationId}")
    ResponseEntity<String> get(@PathVariable UUID applicationId, JwtAuthenticationToken auth) {
        Outcome o = service.get(applicationId, actors.resolve(auth));
        return writer.write(o.response(), false);
    }

    /** Option B: one endpoint; `action` in the body picks the step. */
    @PostMapping("/{applicationId}/actions")
    ResponseEntity<String> act(@PathVariable UUID applicationId,
                               @RequestBody JsonNode body,
                               @RequestHeader(name = "If-Match", required = false) String ifMatch,
                               @RequestHeader(name = "Idempotency-Key", required = false) String idempotencyKey,
                               JwtAuthenticationToken auth) {
        Outcome o = service.act(new ActionRequest(applicationId, body, ifMatch, idempotencyKey, actors.resolve(auth)));
        return writer.write(o.response(), o.replayed());
    }
}
