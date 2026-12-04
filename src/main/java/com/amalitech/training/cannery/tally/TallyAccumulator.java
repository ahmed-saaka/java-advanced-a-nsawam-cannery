package com.amalitech.training.cannery.tally;

import com.amalitech.training.cannery.model.ProductionRecord;
import com.amalitech.training.cannery.model.RecordType;
import com.amalitech.training.cannery.model.TallyResult;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public class TallyAccumulator {

    private final Map<String, Long> lineTotals = new ConcurrentHashMap<>();
    private final AtomicLong heldCases = new AtomicLong();
    private final Set<String> warningMessages = ConcurrentHashMap.newKeySet();

    public void add(ProductionRecord record) {
        if (record.type() == RecordType.STANDARD) {
            lineTotals.merge(record.productionLine(), record.cases(), Long::sum);
        } else if (record.type() == RecordType.QUALITY_HOLD) {
            heldCases.addAndGet(record.cases());
            warningMessages.add(
                    "Held: " + record.cases() + " cases on " + record.productionLine() + ", run " + record.runId()
            );
        }
    }

    public TallyResult snapshot() {
        return new TallyResult(lineTotals, heldCases.get(), warningMessages);
    }
}
