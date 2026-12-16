package com.example.merchant.application.command;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** registrationNumber = Thai juristic person registration number, exactly 13 digits. */
public record BusinessInfoData(
        @NotBlank @Size(max = 200) String shopName,
        @NotNull @Pattern(regexp = "\\d{13}", message = "must be exactly 13 digits") String registrationNumber)
        implements ActionData {
}
