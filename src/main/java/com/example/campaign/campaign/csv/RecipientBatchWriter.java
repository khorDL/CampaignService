package com.example.campaign.campaign.csv;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class RecipientBatchWriter {

    private static final String SQL = """
            INSERT INTO recipient (id, campaign_id, tenant_id, recipient_ref, email, phone)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT (campaign_id, recipient_ref) DO NOTHING
            """;

    private final JdbcTemplate jdbc;

    public RecipientBatchWriter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public int insert(UUID campaignId, UUID tenantId, List<ParsedRecipient> batch) {
        int[] counts = jdbc.batchUpdate(SQL, new BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws SQLException {
                ParsedRecipient r = batch.get(i);
                ps.setObject(1, UUID.randomUUID());
                ps.setObject(2, campaignId);
                ps.setObject(3, tenantId);
                ps.setString(4, r.recipientId());
                ps.setString(5, r.email());
                ps.setString(6, r.phone());
            }

            @Override
            public int getBatchSize() {
                return batch.size();
            }
        });
        int inserted = 0;
        for (int c : counts) {
            if (c > 0) {
                inserted += c;
            }
        }
        return inserted;
    }
}
