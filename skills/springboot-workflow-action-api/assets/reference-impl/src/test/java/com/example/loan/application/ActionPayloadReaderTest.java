package com.example.loan.application;

import com.example.loan.application.InvalidPayloadException.FieldProblem;
import com.example.loan.application.command.DocumentsData;
import com.example.loan.application.command.IncomeData;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class ActionPayloadReaderTest {

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ActionPayloadReader reader = new ActionPayloadReader(mapper,
            Validation.buildDefaultValidatorFactory().getValidator());

    @Test
    void bindsValidData() {
        IncomeData d = reader.read(mapper.readTree("{\"monthlyIncome\":55000,\"employerName\":\"ACME\"}"), IncomeData.class);
        assertThat(d.monthlyIncome()).isEqualByComparingTo(new BigDecimal("55000"));
    }

    @Test
    void rejectsAFieldThatBelongsToAnotherAction() {
        InvalidPayloadException e = catchThrowableOfType(InvalidPayloadException.class, () -> reader.read(
                mapper.readTree("{\"monthlyIncome\":1,\"employerName\":\"A\",\"documentIds\":[\"x\"]}"), IncomeData.class));
        assertThat(e.problems()).extracting(FieldProblem::pointer).containsExactly("/data/documentIds");
        System.out.println("EXB unknown-field " + e.problems());
    }

    @Test
    void reportsTypeMismatchWithPointer() {
        InvalidPayloadException e = catchThrowableOfType(InvalidPayloadException.class, () -> reader.read(
                mapper.readTree("{\"monthlyIncome\":\"lots\",\"employerName\":\"A\"}"), IncomeData.class));
        assertThat(e.problems()).extracting(FieldProblem::pointer).containsExactly("/data/monthlyIncome");
        System.out.println("EXB type-mismatch " + e.problems());
    }

    @Test
    void reportsBeanValidationErrorsAsPointers() {
        InvalidPayloadException e = catchThrowableOfType(InvalidPayloadException.class, () -> reader.read(
                mapper.readTree("{\"monthlyIncome\":-1}"), IncomeData.class));
        assertThat(e.problems()).extracting(FieldProblem::pointer)
                .containsExactly("/data/employerName", "/data/monthlyIncome");
    }

    @Test
    void pointsIntoListElements() {
        InvalidPayloadException e = catchThrowableOfType(InvalidPayloadException.class, () -> reader.read(
                mapper.readTree("{\"documentIds\":[\"ok\",\" \"]}"), DocumentsData.class));
        assertThat(e.problems()).extracting(FieldProblem::pointer).containsExactly("/data/documentIds/1");
    }

    @Test
    void treatsMissingDataAsEmptyObject() {
        InvalidPayloadException e = catchThrowableOfType(InvalidPayloadException.class, () -> reader.read(null, IncomeData.class));
        assertThat(e.problems()).hasSize(2);
    }
}
