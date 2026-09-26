package com.example.campaign.shared;

import java.util.regex.Pattern;

public record PhoneNumber(String value) {

    // Optional leading "+", then 7-15 digits (E.164 allows at most 15).
    private static final Pattern PHONE_PATTERN =
            Pattern.compile("^\\+?\\d{7,15}$");

    public PhoneNumber {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Phone number must not be blank");
        }
        // Strip formatting so "+60 12-345 6789" and "+60123456789" are the same number.
        value = value.replaceAll("[\\s-]", "");
        if (!PHONE_PATTERN.matcher(value).matches()) {
            // No raw value in the message: exceptions end up in logs (PII masking rule).
            throw new IllegalArgumentException("Invalid phone number format");
        }
    }
}
