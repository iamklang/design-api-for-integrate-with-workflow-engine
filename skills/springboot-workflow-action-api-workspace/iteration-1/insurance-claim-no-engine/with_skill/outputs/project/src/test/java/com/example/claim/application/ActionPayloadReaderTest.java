package com.example.claim.application;

import com.example.claim.application.InvalidPayloadException.FieldProblem;
import com.example.claim.application.command.AddEvidenceData;
import com.example.claim.application.command.ApproveData;
import com.example.claim.application.command.StartReviewData;
import com.example.claim.application.command.SubmitClaimData;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class ActionPayloadReaderTest {

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ActionPayloadReader reader = new ActionPayloadReader(mapper,
            Validation.buildDefaultValidatorFactory().getValidator());

    private InvalidPayloadException fails(String json, Class<? extends com.example.claim.application.command.ActionData> type) {
        return catchThrowableOfType(InvalidPayloadException.class, () -> reader.read(mapper.readTree(json), type));
    }

    @Test
    void bindsValidSubmitClaim() {
        SubmitClaimData d = reader.read(mapper.readTree(
                "{\"policyNumber\":\"POL-1\",\"incidentDate\":\"2026-01-10\",\"amount\":15000.50}"), SubmitClaimData.class);
        assertThat(d.amount()).isEqualByComparingTo(new BigDecimal("15000.50"));
        assertThat(d.incidentDate()).isEqualTo(LocalDate.of(2026, 1, 10));
    }

    @Test
    void incidentDateMustBeInThePastAndAmountPositive() {
        String tomorrow = LocalDate.now().plusDays(1).toString();
        InvalidPayloadException e = fails("{\"policyNumber\":\"POL-1\",\"incidentDate\":\"" + tomorrow + "\",\"amount\":0}",
                SubmitClaimData.class);
        assertThat(e.problems()).extracting(FieldProblem::pointer).containsExactly("/data/amount", "/data/incidentDate");
    }

    @Test
    void todayIsNotInThePast() {
        String today = LocalDate.now().toString();
        InvalidPayloadException e = fails("{\"policyNumber\":\"POL-1\",\"incidentDate\":\"" + today + "\",\"amount\":1}",
                SubmitClaimData.class);
        assertThat(e.problems()).extracting(FieldProblem::pointer).containsExactly("/data/incidentDate");
    }

    @Test
    void rejectsAFieldThatBelongsToAnotherAction() {
        InvalidPayloadException e = fails("{\"approvedAmount\":1,\"reason\":\"x\"}", ApproveData.class);
        assertThat(e.problems()).extracting(FieldProblem::pointer).containsExactly("/data/reason");
    }

    @Test
    void startReviewAcceptsEmptyDataButNoFields() {
        assertThat(reader.read(null, StartReviewData.class)).isNotNull();
        assertThat(reader.read(mapper.readTree("{}"), StartReviewData.class)).isNotNull();
        InvalidPayloadException e = fails("{\"note\":\"hi\"}", StartReviewData.class);
        assertThat(e.problems()).extracting(FieldProblem::pointer).containsExactly("/data/note");
    }

    @Test
    void reportsTypeMismatchWithPointer() {
        InvalidPayloadException e = fails("{\"policyNumber\":\"P\",\"incidentDate\":\"yesterday\",\"amount\":1}", SubmitClaimData.class);
        assertThat(e.problems()).extracting(FieldProblem::pointer).containsExactly("/data/incidentDate");
    }

    @Test
    void pointsIntoListElements() {
        InvalidPayloadException e = fails("{\"fileIds\":[\"f-1\",\" \"]}", AddEvidenceData.class);
        assertThat(e.problems()).extracting(FieldProblem::pointer).containsExactly("/data/fileIds/1");
    }

    @Test
    void emptyEvidenceListIsRejected() {
        InvalidPayloadException e = fails("{\"fileIds\":[]}", AddEvidenceData.class);
        assertThat(e.problems()).extracting(FieldProblem::pointer).containsExactly("/data/fileIds");
    }

    @Test
    void dataMustBeAnObject() {
        InvalidPayloadException e = fails("[1]", AddEvidenceData.class);
        assertThat(e.problems()).extracting(FieldProblem::pointer).containsExactly("/data");
    }
}
