package com.example.merchant.application;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/** Drives the service directly (no HTTP) through the steps up to KYC_DOCUMENTS_SUBMITTED. */
public final class OnboardingFixtures {

    private static final AtomicInteger KEYS = new AtomicInteger();

    public static final String BUSINESS = "{\"action\":\"SUBMIT_BUSINESS_INFO\",\"data\":{\"shopName\":\"Shop\",\"registrationNumber\":\"0105556000001\"}}";
    public static final String BANK = "{\"action\":\"SUBMIT_BANK_ACCOUNT\",\"data\":{\"bankCode\":\"004\",\"accountNumber\":\"1234567890\"}}";
    public static final String KYC = "{\"action\":\"SUBMIT_KYC_DOCUMENTS\",\"data\":{\"documentIds\":[\"doc-1\"]}}";
    public static final String SUBMIT = "{\"action\":\"SUBMIT\",\"data\":{\"termsAccepted\":true}}";

    private OnboardingFixtures() {
    }

    public static ActionCommand command(JsonMapper json, RequestFingerprint fp, UUID id, long version, String body,
                                        String key, Actor actor) {
        JsonNode node = json.readTree(body);
        return new ActionCommand(id, node.get("action").asString(), node.get("data"),
                VersionPrecondition.parseIfMatch("\"" + version + "\""), key, fp.of(node), actor);
    }

    public static MerchantOnboardingView run(MerchantOnboardingService service, JsonMapper json, RequestFingerprint fp,
                                             MerchantOnboardingView view, String body, Actor actor) {
        return service.execute(command(json, fp, view.id(), view.version(), body,
                "fixture-key-" + KEYS.incrementAndGet(), actor)).view();
    }

    public static MerchantOnboardingView readyToSubmit(MerchantOnboardingService service, JsonMapper json,
                                                       RequestFingerprint fp, Actor merchant) {
        MerchantOnboardingView v = service.open(merchant);
        v = run(service, json, fp, v, BUSINESS, merchant);
        v = run(service, json, fp, v, BANK, merchant);
        return run(service, json, fp, v, KYC, merchant);
    }
}
