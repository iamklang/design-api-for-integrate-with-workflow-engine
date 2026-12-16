package com.example.merchant.api;

import com.example.merchant.application.ActionCommand;
import com.example.merchant.application.Actor;
import com.example.merchant.application.MerchantOnboardingService;
import com.example.merchant.application.MerchantOnboardingService.ActionResult;
import com.example.merchant.application.MerchantOnboardingView;
import com.example.merchant.application.RequestFingerprint;
import com.example.merchant.application.VersionPrecondition;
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
@RequestMapping("/merchant-onboardings")
class MerchantOnboardingController {

    private final MerchantOnboardingService service;
    private final RequestFingerprint fingerprint;
    private final JsonMapper jsonMapper;

    MerchantOnboardingController(MerchantOnboardingService service, RequestFingerprint fingerprint, JsonMapper jsonMapper) {
        this.service = service;
        this.fingerprint = fingerprint;
        this.jsonMapper = jsonMapper;
    }

    @PostMapping
    ResponseEntity<MerchantOnboardingView> open(Authentication auth, UriComponentsBuilder uri) {
        MerchantOnboardingView view = service.open(actorOf(auth));
        return ResponseEntity.created(uri.path("/merchant-onboardings/{id}").build(view.id()))
                .eTag(VersionPrecondition.etagOf(view.version()))
                .body(view);
    }

    @GetMapping("/{id}")
    ResponseEntity<MerchantOnboardingView> get(@PathVariable UUID id, Authentication auth) {
        MerchantOnboardingView view = service.get(id, actorOf(auth));
        return ResponseEntity.ok().eTag(VersionPrecondition.etagOf(view.version())).body(view);
    }

    /** Option B: one endpoint, the action is named in the body. */
    @PostMapping("/{id}/actions")
    ResponseEntity<MerchantOnboardingView> act(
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
