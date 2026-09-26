package com.example.campaign.shared;

import java.util.regex.Pattern;

public record EmailAddress (String value) {
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    public EmailAddress {
        if(value == null || value.isBlank()){
            throw new IllegalArgumentException("Email address cannot be null or blank");
        }

        if(!EMAIL_PATTERN.matcher(value).matches()){
            // No raw value in the message: exceptions end up in logs (PII masking rule).
            throw new IllegalArgumentException("Invalid email address format");
        }
    }
}
