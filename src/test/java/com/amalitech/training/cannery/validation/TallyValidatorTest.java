package com.amalitech.training.cannery.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.amalitech.training.cannery.model.TallyResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TallyValidatorTest {

    @TempDir
    Path tempDirectory;

    private final TallyValidator validator = new TallyValidator();

    @Test
    void acceptsMatchingTotals() {
        TallyResult result = new TallyResult(
                Map.of("LINE_A", 20L),
                4,
                Set.of("Held: 4 cases on LINE_A, run H-1")
        );
        TallyValidator.ExpectedAggregate aggregate =
                new TallyValidator.ExpectedAggregate(20, 4, 1);

        assertTrue(validator.differences(result, result, aggregate).isEmpty());
    }

    @Test
    void reportsIncorrectTotals() {
        TallyResult actual = new TallyResult(Map.of("LINE_A", 18L), 3, Set.of());
        TallyResult expectedFromLogs = new TallyResult(
                Map.of("LINE_A", 20L),
                4,
                Set.of("Held: 4 cases on LINE_A, run H-1")
        );
        TallyValidator.ExpectedAggregate aggregate =
                new TallyValidator.ExpectedAggregate(20, 4, 1);

        var differences = validator.differences(actual, expectedFromLogs, aggregate);

        assertTrue(
                differences.contains("grand shippable total differs from expected")
        );
        assertTrue(
                differences.contains("held-case total differs from expected")
        );
    }

    @Test
    void rejectsExpectedAggregateWithWrongNumberOfValues() throws IOException {
        Path expectedFile = tempDirectory.resolve("EXPECTED.txt");
        Files.writeString(expectedFile, "20,4");

        IOException exception = assertThrows(
                IOException.class,
                () -> validator.readExpectedAggregate(expectedFile)
        );

        assertTrue(exception.getMessage().contains(expectedFile.toString()));
    }

    @Test
    void rejectsNonNumericExpectedAggregateValue() throws IOException {
        Path expectedFile = tempDirectory.resolve("EXPECTED.txt");
        Files.writeString(expectedFile, "twenty,4,1");

        IOException exception = assertThrows(
                IOException.class,
                () -> validator.readExpectedAggregate(expectedFile)
        );

        assertTrue(exception.getMessage().contains("Invalid numeric grand total"));
        assertTrue(exception.getMessage().contains(expectedFile.toString()));
    }

    @Test
    void rejectsNegativeExpectedAggregateValue() throws IOException {
        Path expectedFile = tempDirectory.resolve("EXPECTED.txt");
        Files.writeString(expectedFile, "20,-4,1");

        IOException exception = assertThrows(
                IOException.class,
                () -> validator.readExpectedAggregate(expectedFile)
        );

        assertTrue(exception.getMessage().contains("non-negative"));
        assertTrue(exception.getMessage().contains(expectedFile.toString()));
    }

    @Test
    void reportsPerLineDifferencesWhenGrandTotalsMatch() {
        TallyResult actual = new TallyResult(Map.of("LINE_A", 18L, "LINE_B", 32L), 4, Set.of());
        TallyResult expectedFromLogs =
                new TallyResult(Map.of("LINE_A", 20L, "LINE_B", 30L), 4, Set.of());
        TallyValidator.ExpectedAggregate aggregate =
                new TallyValidator.ExpectedAggregate(50, 4, 0);

        var differences = validator.differences(actual, expectedFromLogs, aggregate);

        assertTrue(
                differences.contains("per-line production totals differ from input-derived totals")
        );
        assertFalse(differences.contains("grand shippable total differs from expected"));
    }

    @Test
    void reportsWarningMessageAndCountDifferences() {
        TallyResult actual =
                new TallyResult(Map.of("LINE_A", 50L), 4, Set.of("Actual warning"));
        TallyResult expectedFromLogs = new TallyResult(
                Map.of("LINE_A", 50L),
                4,
                Set.of("Expected warning 1", "Expected warning 2")
        );
        TallyValidator.ExpectedAggregate aggregate =
                new TallyValidator.ExpectedAggregate(50, 4, 2);

        var differences = validator.differences(actual, expectedFromLogs, aggregate);

        assertTrue(differences.contains("warning messages differ from input-derived messages"));
        assertTrue(differences.contains("warning count differs from EXPECTED.txt"));
    }
}
