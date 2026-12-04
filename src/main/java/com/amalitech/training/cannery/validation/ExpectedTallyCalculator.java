package com.amalitech.training.cannery.validation;

import com.amalitech.training.cannery.io.ShiftLogReader;
import com.amalitech.training.cannery.model.ProductionRecord;
import com.amalitech.training.cannery.model.RecordType;
import com.amalitech.training.cannery.model.TallyResult;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class ExpectedTallyCalculator {

    private final ShiftLogReader logReader;

    public ExpectedTallyCalculator(ShiftLogReader logReader) {
        this.logReader = logReader;
    }

    public TallyResult calculate(Path dataDirectory) throws IOException {
        Map<String, Long> lineTotals = new HashMap<>();
        Set<String> warningMessages = new HashSet<>();
        long heldCases = 0;

        for (Path file : logReader.listLogFiles(dataDirectory)) {
            for (ProductionRecord record : logReader.readRecords(file)) {
                if (record.type() == RecordType.STANDARD) {
                    lineTotals.merge(record.productionLine(), record.cases(), Long::sum);
                } else if (record.type() == RecordType.QUALITY_HOLD) {
                    heldCases += record.cases();
                    warningMessages.add(
                            "Held: " + record.cases() + " cases on "
                                    + record.productionLine() + ", run " + record.runId()
                    );
                }
            }
        }

        return new TallyResult(lineTotals, heldCases, warningMessages);
    }
}
