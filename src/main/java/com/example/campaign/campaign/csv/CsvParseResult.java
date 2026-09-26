package com.example.campaign.campaign.csv;

import java.util.List;

public record CsvParseResult(int accepted, int rejected, List<RowError> errors) {
}
