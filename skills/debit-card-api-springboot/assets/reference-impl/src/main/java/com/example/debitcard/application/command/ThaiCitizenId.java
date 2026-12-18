package com.example.debitcard.application.command;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Check digit of a 13-digit Thai citizen id: (11 - sum(d[i] * (13 - i)) mod 11) mod 10, i = 0..11. */
@Documented
@Constraint(validatedBy = ThaiCitizenId.Validator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface ThaiCitizenId {
    String message() default "has an invalid check digit";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<ThaiCitizenId, String> {
        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            if (value == null || !value.matches("[0-9]{13}")) {
                return true; // @NotNull and @Pattern report these
            }
            return isValidCitizenId(value);
        }

        public static boolean isValidCitizenId(String id) {
            int sum = 0;
            for (int i = 0; i < 12; i++) {
                sum += (id.charAt(i) - '0') * (13 - i);
            }
            return (11 - sum % 11) % 10 == id.charAt(12) - '0';
        }
    }
}
