package com.amalitech.training.cannery.model;

import java.util.Map;
import java.util.Set;

public record TallyResult(
        Map<String, Long> lineTotals,
        long heldCases,
        Set<String> warningMessages
) {
    public TallyResult {
        lineTotals = Map.copyOf(lineTotals);
        warningMessages = Set.copyOf(warningMessages);
    }

    public long grandTotal() {
        long total = 0;
        for (long cases : lineTotals.values()) {
            total += cases;
        }
        return total;
    }
}
