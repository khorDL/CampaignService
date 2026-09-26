package com.example.campaign.campaign.csv;

import java.util.List;

public class InvalidCsvException extends RuntimeException {

    private final List<RowError> errors;

    public InvalidCsvException(String message) {
        this(message, List.of());
    }

    public InvalidCsvException(String message, List<RowError> errors) {
        super(message);
        this.errors = errors;
    }

    public List<RowError> getErrors() {
        return errors;
    }
}
