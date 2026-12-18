package com.example.debitcard.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public class ConsentPurpose {
    @Column(name = "purpose_code", nullable = false, length = 40)
    private String purposeCode;
    @Column(nullable = false)
    private boolean granted;

    protected ConsentPurpose() {
    }

    public ConsentPurpose(String purposeCode, boolean granted) {
        this.purposeCode = purposeCode;
        this.granted = granted;
    }

    public String getPurposeCode() { return purposeCode; }
    public boolean isGranted() { return granted; }
}
