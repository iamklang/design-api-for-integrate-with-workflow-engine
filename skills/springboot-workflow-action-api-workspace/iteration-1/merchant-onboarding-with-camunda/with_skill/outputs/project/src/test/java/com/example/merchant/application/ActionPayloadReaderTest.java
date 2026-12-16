package com.example.merchant.application;

import com.example.merchant.application.InvalidPayloadException.FieldProblem;
import com.example.merchant.application.command.BankAccountData;
import com.example.merchant.application.command.BusinessInfoData;
import com.example.merchant.application.command.KycDocumentsData;
import com.example.merchant.application.command.RejectData;
import com.example.merchant.application.command.SubmitData;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class ActionPayloadReaderTest {

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ActionPayloadReader reader = new ActionPayloadReader(mapper,
            Validation.buildDefaultValidatorFactory().getValidator());

    private InvalidPayloadException fail(String json, Class<? extends com.example.merchant.application.command.ActionData> type) {
        return catchThrowableOfType(InvalidPayloadException.class,
                () -> reader.read(json == null ? null : mapper.readTree(json), type));
    }

    @Test
    void bindsValidBusinessInfo() {
        BusinessInfoData d = reader.read(mapper.readTree(
                "{\"shopName\":\"Khao Man Gai\",\"registrationNumber\":\"0105556000001\"}"), BusinessInfoData.class);
        assertThat(d.registrationNumber()).isEqualTo("0105556000001");
    }

    @Test
    void registrationNumberMustBeExactly13Digits() {
        assertThat(fail("{\"shopName\":\"A\",\"registrationNumber\":\"010555600000\"}", BusinessInfoData.class).problems())
                .extracting(FieldProblem::pointer).containsExactly("/data/registrationNumber");
        assertThat(fail("{\"shopName\":\"A\",\"registrationNumber\":\"01055560000012\"}", BusinessInfoData.class).problems())
                .extracting(FieldProblem::pointer).containsExactly("/data/registrationNumber");
        assertThat(fail("{\"shopName\":\"A\",\"registrationNumber\":\"010555600000X\"}", BusinessInfoData.class).problems())
                .extracting(FieldProblem::detail).containsExactly("must be exactly 13 digits");
    }

    @Test
    void accountNumberMustBe10To12Digits() {
        assertThat(reader.read(mapper.readTree("{\"bankCode\":\"004\",\"accountNumber\":\"1234567890\"}"), BankAccountData.class))
                .isNotNull();
        assertThat(reader.read(mapper.readTree("{\"bankCode\":\"004\",\"accountNumber\":\"123456789012\"}"), BankAccountData.class))
                .isNotNull();
        assertThat(fail("{\"bankCode\":\"004\",\"accountNumber\":\"123456789\"}", BankAccountData.class).problems())
                .extracting(FieldProblem::pointer).containsExactly("/data/accountNumber");
        assertThat(fail("{\"bankCode\":\"004\",\"accountNumber\":\"1234567890123\"}", BankAccountData.class).problems())
                .extracting(FieldProblem::pointer).containsExactly("/data/accountNumber");
        assertThat(fail("{\"bankCode\":\"KBANK\",\"accountNumber\":\"1234567890\"}", BankAccountData.class).problems())
                .extracting(FieldProblem::pointer).containsExactly("/data/bankCode");
    }

    @Test
    void rejectsAFieldThatBelongsToAnotherAction() {
        InvalidPayloadException e = fail(
                "{\"bankCode\":\"004\",\"accountNumber\":\"1234567890\",\"shopName\":\"x\"}", BankAccountData.class);
        assertThat(e.problems()).extracting(FieldProblem::pointer).containsExactly("/data/shopName");
    }

    @Test
    void reportsTypeMismatchWithPointer() {
        InvalidPayloadException e = fail("{\"documentIds\":\"doc-1\"}", KycDocumentsData.class);
        assertThat(e.problems()).extracting(FieldProblem::pointer).containsExactly("/data/documentIds");
    }

    @Test
    void kycNeedsAtLeastOneDocument() {
        assertThat(fail("{\"documentIds\":[]}", KycDocumentsData.class).problems())
                .extracting(FieldProblem::pointer).containsExactly("/data/documentIds");
    }

    @Test
    void pointsIntoListElements() {
        assertThat(fail("{\"documentIds\":[\"ok\",\" \"]}", KycDocumentsData.class).problems())
                .extracting(FieldProblem::pointer).containsExactly("/data/documentIds/1");
    }

    @Test
    void submitRequiresTermsAccepted() {
        assertThat(fail("{\"termsAccepted\":false}", SubmitData.class).problems())
                .extracting(FieldProblem::pointer).containsExactly("/data/termsAccepted");
        assertThat(fail("{}", SubmitData.class).problems())
                .extracting(FieldProblem::pointer).containsExactly("/data/termsAccepted");
    }

    @Test
    void rejectRequiresAReason() {
        assertThat(fail(null, RejectData.class).problems())
                .extracting(FieldProblem::pointer).containsExactly("/data/reason");
    }

    @Test
    void dataMustBeAnObject() {
        assertThat(fail("[1]", SubmitData.class).problems())
                .extracting(FieldProblem::pointer).containsExactly("/data");
    }

    @Test
    void treatsMissingDataAsEmptyObject() {
        assertThat(fail(null, BusinessInfoData.class).problems())
                .extracting(FieldProblem::pointer).containsExactly("/data/registrationNumber", "/data/shopName");
    }
}
