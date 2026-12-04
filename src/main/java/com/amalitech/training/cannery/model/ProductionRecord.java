package com.amalitech.training.cannery.model;

public record ProductionRecord(String productionLine, String runId, RecordType type, long cases) {
}
