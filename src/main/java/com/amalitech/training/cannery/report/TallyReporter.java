package com.amalitech.training.cannery.report;

import com.amalitech.training.cannery.model.TallyResult;
import java.util.TreeMap;

public class TallyReporter {

    public void print(TallyResult result) {
        System.out.println("Shippable cases per line:");
        new TreeMap<>(result.lineTotals())
                .forEach((line, cases) -> System.out.println("  " + line + ": " + cases));
        System.out.println("Held cases: " + result.heldCases()
                + " (" + result.warningMessages().size() + " held runs)");
        System.out.println("Grand shippable total: " + result.grandTotal());
    }
}
