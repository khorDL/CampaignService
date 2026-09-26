package com.example.campaign.campaign.csv;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import com.example.campaign.campaign.Channel;
import com.example.campaign.shared.EmailAddress;
import com.example.campaign.shared.PhoneNumber;

public class CsvRecipientParser {

    public static final String EXPECTED_HEADER = "recipientId,email,phone";
    static final int MAX_REPORTED_ERRORS = 20;

    private final int batchSize;

    public CsvRecipientParser(int batchSize) {
        this.batchSize = batchSize;
    }

    public CsvParseResult parse(InputStream in, Channel channel,
                                Consumer<List<ParsedRecipient>> batchSink) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));

        String header = reader.readLine();
        if (header == null) {
            throw new InvalidCsvException("CSV file is empty");
        }
        header = header.replace("﻿", "").replace(" ", ""); // Excel adds a BOM
        if (!header.equalsIgnoreCase(EXPECTED_HEADER)) {
            throw new InvalidCsvException("CSV header must be exactly: " + EXPECTED_HEADER);
        }

        List<ParsedRecipient> batch = new ArrayList<>(batchSize);
        List<RowError> errors = new ArrayList<>();
        int accepted = 0;
        int rejected = 0;
        int lineNo = 1;

        String line;
        while ((line = reader.readLine()) != null) {
            lineNo++;
            if (line.isBlank()) {
                continue;
            }
            try {
                batch.add(parseRow(line, channel));
                accepted++;
            } catch (IllegalArgumentException e) {
                rejected++;
                if (errors.size() < MAX_REPORTED_ERRORS) {
                    errors.add(new RowError(lineNo, e.getMessage()));
                }
            }
            if (batch.size() == batchSize) {
                batchSink.accept(batch);
                batch = new ArrayList<>(batchSize);
            }
        }
        if (!batch.isEmpty()) {
            batchSink.accept(batch);
        }
        return new CsvParseResult(accepted, rejected, errors);
    }

    ParsedRecipient parseRow(String line, Channel channel) {
        String[] cols = line.split(",", -1); // -1 keeps trailing empty columns ("r1,a@b.com,")
        if (cols.length != 3) {
            throw new IllegalArgumentException("Expected 3 columns but found " + cols.length);
        }
        String recipientId = cols[0].trim();
        String rawEmail = cols[1].trim();
        String rawPhone = cols[2].trim();

        if (recipientId.isEmpty()) {
            throw new IllegalArgumentException("recipientId is required");
        }
        if (recipientId.length() > 255) {
            throw new IllegalArgumentException("recipientId is longer than 255 characters");
        }
        if (channel == Channel.EMAIL && rawEmail.isEmpty()) {
            throw new IllegalArgumentException("email is required for EMAIL campaigns");
        }
        if ((channel == Channel.SMS || channel == Channel.PUSH) && rawPhone.isEmpty()) {
            throw new IllegalArgumentException("phone is required for " + channel + " campaigns");
        }

        String email = rawEmail.isEmpty() ? null : new EmailAddress(rawEmail).value();
        String phone = rawPhone.isEmpty() ? null : new PhoneNumber(rawPhone).value();
        return new ParsedRecipient(recipientId, email, phone);
    }
}
