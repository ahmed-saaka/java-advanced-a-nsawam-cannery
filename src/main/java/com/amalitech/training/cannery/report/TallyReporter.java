package com.amalitech.training.cannery.report;

import com.amalitech.training.cannery.model.TallyResult;
import java.io.PrintStream;
import java.util.Objects;
import java.util.TreeMap;

public class TallyReporter {

    private final PrintStream output;

    public TallyReporter() {
        this(System.out);
    }

    public TallyReporter(PrintStream output) {
        this.output = Objects.requireNonNull(output);
    }

    public void print(TallyResult result) {
        output.println("Shippable cases per line:");
        new TreeMap<>(result.lineTotals())
                .forEach((line, cases) -> output.println("  " + line + ": " + cases));
        output.println("Held cases: " + result.heldCases()
                + " (" + result.warningMessages().size() + " held runs)");
        output.println("Grand shippable total: " + result.grandTotal());
    }
}
