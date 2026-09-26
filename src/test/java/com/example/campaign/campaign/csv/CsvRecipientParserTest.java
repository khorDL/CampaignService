package com.example.campaign.campaign.csv;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.example.campaign.campaign.Channel;

class CsvRecipientParserTest {

    private final CsvRecipientParser parser = new CsvRecipientParser(2); // tiny batch to test batching
    private final List<List<ParsedRecipient>> batches = new ArrayList<>();

    private CsvParseResult parse(String csv, Channel channel) throws IOException {
        return parser.parse(stream(csv), channel, batch -> batches.add(List.copyOf(batch)));
    }

    @Test
    void validRows_areAcceptedAndNormalised() throws IOException {
        CsvParseResult r = parse("""
                recipientId,email,phone
                r1,John@Example.com,+60 12-345 6789
                """, Channel.SMS);

        assertEquals(1, r.accepted());
        assertEquals(0, r.rejected());
        ParsedRecipient p = batches.get(0).get(0);
        assertEquals("r1", p.recipientId());
        assertEquals("+60123456789", p.phone());
    }

    @Test
    void rowsAreDeliveredInBatches() throws IOException {
        CsvParseResult r = parse("""
                recipientId,email,phone
                r1,,+60111111111
                r2,,+60122222222
                r3,,+60133333333
                """, Channel.SMS);

        assertEquals(3, r.accepted());
        assertEquals(2, batches.size());          // [r1,r2] then [r3]
        assertEquals(2, batches.get(0).size());
        assertEquals(1, batches.get(1).size());
    }

    @Test
    void badRows_areRejectedWithLineNumber_andGoodRowsStillPass() throws IOException {
        CsvParseResult r = parse("""
                recipientId,email,phone
                r1,,+60111111111
                r2,,not-a-phone
                ,,+60133333333
                r4,,
                r5,too,many,columns
                """, Channel.SMS);

        assertEquals(1, r.accepted());
        assertEquals(4, r.rejected());
        assertEquals(3, r.errors().get(0).line());      // line 1 is the header
        assertEquals("Invalid phone number format", r.errors().get(0).reason());
        assertEquals("recipientId is required", r.errors().get(1).reason());
        assertEquals("phone is required for SMS campaigns", r.errors().get(2).reason());
    }

    @Test
    void errorReasons_neverContainTheRowData() throws IOException {
        CsvParseResult r = parse("""
                recipientId,email,phone
                r1,secret@nowhere,
                """, Channel.EMAIL);

        assertFalse(r.errors().get(0).reason().contains("secret"));
    }

    @Test
    void emailCampaign_needsEmail_phoneOptional() throws IOException {
        CsvParseResult r = parse("""
                recipientId,email,phone
                r1,a@example.com,
                r2,,+60111111111
                """, Channel.EMAIL);

        assertEquals(1, r.accepted());
        assertNull(batches.get(0).get(0).phone());
        assertEquals("email is required for EMAIL campaigns", r.errors().get(0).reason());
    }

    @Test
    void wrongHeader_rejectsWholeFile() {
        var ex = assertThrows(InvalidCsvException.class,
                () -> parse("id,mail,mobile\nr1,a@b.com,+60111111111\n", Channel.SMS));
        assertTrue(ex.getMessage().contains("recipientId,email,phone"));
    }

    @Test
    void excelBomAndSpacesInHeader_areTolerated() throws IOException {
        CsvParseResult r = parse("﻿recipientId, email, phone\nr1,,+60111111111\n", Channel.SMS);
        assertEquals(1, r.accepted());
    }

    @Test
    void emptyFile_isRejected() {
        assertThrows(InvalidCsvException.class, () -> parse("", Channel.SMS));
    }

    @Test
    void reportedErrors_areCapped() throws IOException {
        StringBuilder csv = new StringBuilder("recipientId,email,phone\n");
        for (int i = 0; i < 50; i++) {
            csv.append("r").append(i).append(",,bad\n");
        }
        CsvParseResult r = parse(csv.toString(), Channel.SMS);

        assertEquals(50, r.rejected());
        assertEquals(CsvRecipientParser.MAX_REPORTED_ERRORS, r.errors().size());
    }

    @Test
    void largeFile_isStreamed_notLoadedIntoMemory() throws IOException {
        // 200k rows generated on the fly: the parser only ever sees a stream, never the whole file.
        int rows = 200_000;
        InputStream generated = new GeneratedCsvStream(rows);
        CsvRecipientParser bigBatches = new CsvRecipientParser(1000);
        int[] batchCount = {0};

        CsvParseResult r = bigBatches.parse(generated, Channel.SMS, batch -> batchCount[0]++);

        assertEquals(rows, r.accepted());
        assertEquals(200, batchCount[0]);
    }

    private static InputStream stream(String s) {
        return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));
    }

    private static final class GeneratedCsvStream extends InputStream {
        private final int rows;
        private int row = -1;
        private byte[] current = "recipientId,email,phone\n".getBytes(StandardCharsets.UTF_8);
        private int pos;

        GeneratedCsvStream(int rows) {
            this.rows = rows;
        }

        @Override
        public int read() {
            if (pos == current.length) {
                row++;
                if (row >= rows) {
                    return -1;
                }
                current = ("r" + row + ",,+601" + String.format("%08d", row) + "\n")
                        .getBytes(StandardCharsets.UTF_8);
                pos = 0;
            }
            return current[pos++];
        }
    }
}
