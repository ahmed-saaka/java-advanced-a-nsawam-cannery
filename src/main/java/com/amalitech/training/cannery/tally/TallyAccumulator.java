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
        boolean heldRecord = switch (record.type()) {
            case STANDARD -> {
                lineTotals.merge(record.productionLine(), record.cases(), Long::sum);
                yield false;
            }
            case QUALITY_HOLD -> {
                warningMessages.add(
                        "Held: " + record.cases() + " cases on "
                                + record.productionLine() + ", run " + record.runId()
                );
                yield true;
            }
        };
        if (heldRecord) {
            heldCases.addAndGet(record.cases());
        }
    }

    public TallyResult snapshot() {
        return new TallyResult(lineTotals, heldCases.get(), warningMessages);
    }
}
