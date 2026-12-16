package com.example.loan.api;

import com.example.loan.application.ActionCommand;
import com.example.loan.application.Actor;
import com.example.loan.application.LoanApplicationService;
import com.example.loan.application.LoanApplicationService.ActionResult;
import com.example.loan.application.LoanApplicationView;
import com.example.loan.application.RequestFingerprint;
import com.example.loan.application.VersionPrecondition;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.json.JsonMapper;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/loan-applications")
class LoanApplicationController {

    private final LoanApplicationService service;
    private final RequestFingerprint fingerprint;
    private final JsonMapper jsonMapper;

    LoanApplicationController(LoanApplicationService service, RequestFingerprint fingerprint, JsonMapper jsonMapper) {
        this.service = service;
        this.fingerprint = fingerprint;
        this.jsonMapper = jsonMapper;
    }

    @PostMapping
    ResponseEntity<LoanApplicationView> open(Authentication auth, UriComponentsBuilder uri) {
        LoanApplicationView view = service.open(actorOf(auth));
        return ResponseEntity.created(uri.path("/loan-applications/{id}").build(view.id()))
                .eTag(VersionPrecondition.etagOf(view.version()))
                .body(view);
    }

    @GetMapping("/{id}")
    ResponseEntity<LoanApplicationView> get(@PathVariable UUID id, Authentication auth) {
        LoanApplicationView view = service.get(id, actorOf(auth));
        return ResponseEntity.ok().eTag(VersionPrecondition.etagOf(view.version())).body(view);
    }

    /** Option B: one endpoint, the action is named in the body. */
    @PostMapping("/{id}/actions")
    ResponseEntity<LoanApplicationView> act(
            @PathVariable UUID id,
            @RequestHeader(name = "If-Match", required = false) String ifMatch,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[A-Za-z0-9_\\-:.]{8,128}") String idempotencyKey,
            @Valid @RequestBody ActionRequest body,
            Authentication auth) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new PreconditionRequiredException();
        }
        ActionCommand cmd = new ActionCommand(id, body.action(), body.data(),
                VersionPrecondition.parseIfMatch(ifMatch), idempotencyKey,
                fingerprint.of(jsonMapper.valueToTree(body)), actorOf(auth));
        ActionResult result = service.execute(cmd);
        ResponseEntity.BodyBuilder response = ResponseEntity.ok()
                .eTag(VersionPrecondition.etagOf(result.view().version()));
        if (result.replayed()) {
            response.header("Idempotent-Replayed", "true"); // project convention, not part of the IETF draft
        }
        return response.body(result.view());
    }

    private static Actor actorOf(Authentication auth) {
        Set<String> roles = auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> a.substring("ROLE_".length()))
                .collect(Collectors.toUnmodifiableSet());
        return new Actor(auth.getName(), roles);
    }
}
