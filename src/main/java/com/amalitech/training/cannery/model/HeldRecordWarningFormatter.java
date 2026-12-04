package com.amalitech.training.cannery.model;

public final class HeldRecordWarningFormatter {

    private HeldRecordWarningFormatter() {
    }

    public static String format(ProductionRecord record) {
        return "Held: " + record.cases() + " cases on "
                + record.productionLine() + ", run " + record.runId();
    }
}
