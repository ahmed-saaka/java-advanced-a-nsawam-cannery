package com.amalitech.training.cannery.validation;

import com.amalitech.training.cannery.model.TallyResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class TallyValidator {

    public ExpectedAggregate readExpectedAggregate(Path expectedFile) throws IOException {
        String[] values = Files.readString(expectedFile).split(",", -1);
        if (values.length != 3) {
            throw new IOException("Expected exactly three aggregate values in " + expectedFile);
        }

        long grandTotal = parseNonNegativeValue(values[0], "grand total", expectedFile);
        long heldCases = parseNonNegativeValue(values[1], "held-case total", expectedFile);
        long warningCount = parseNonNegativeValue(values[2], "warning count", expectedFile);
        if (warningCount > Integer.MAX_VALUE) {
            throw new IOException("Warning count exceeds the supported range in " + expectedFile);
        }

        return new ExpectedAggregate(grandTotal, heldCases, (int) warningCount);
    }

    private static long parseNonNegativeValue(
            String value,
            String name,
            Path expectedFile
    ) throws IOException {
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IOException("Expected a non-empty numeric " + name + " in " + expectedFile);
        }

        try {
            long parsed = Long.parseLong(trimmed);
            if (parsed < 0) {
                throw new IOException("Expected a non-negative " + name + " in " + expectedFile);
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw new IOException("Invalid numeric " + name + " in " + expectedFile, ex);
        }
    }

    public List<String> differences(
            TallyResult actual,
            TallyResult expectedFromLogs,
            ExpectedAggregate expectedAggregate
    ) {
        List<String> differences = new ArrayList<>();

        if (expectedFromLogs.grandTotal() != expectedAggregate.grandTotal()) {
            differences.add("input-derived grand total differs from EXPECTED.txt");
        }
        if (actual.grandTotal() != expectedFromLogs.grandTotal()
                || actual.grandTotal() != expectedAggregate.grandTotal()) {
            differences.add("grand shippable total differs from expected");
        }
        if (!actual.lineTotals().equals(expectedFromLogs.lineTotals())) {
            differences.add("per-line production totals differ from input-derived totals");
        }
        if (expectedFromLogs.heldCases() != expectedAggregate.heldCases()
                || actual.heldCases() != expectedFromLogs.heldCases()
                || actual.heldCases() != expectedAggregate.heldCases()) {
            differences.add("held-case total differs from expected");
        }
        if (!actual.warningMessages().equals(expectedFromLogs.warningMessages())) {
            differences.add("warning messages differ from input-derived messages");
        }
        if (expectedFromLogs.warningMessages().size() != expectedAggregate.warningCount()
                || actual.warningMessages().size() != expectedAggregate.warningCount()) {
            differences.add("warning count differs from EXPECTED.txt");
        }

        return differences;
    }

    public record ExpectedAggregate(long grandTotal, long heldCases, int warningCount) {
    }
}
