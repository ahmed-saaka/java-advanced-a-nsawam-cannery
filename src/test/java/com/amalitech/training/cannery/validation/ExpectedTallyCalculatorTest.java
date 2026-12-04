package com.amalitech.training.cannery.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.amalitech.training.cannery.io.ShiftLogReader;
import com.amalitech.training.cannery.io.ShiftRecordParser;
import com.amalitech.training.cannery.model.TallyResult;
import com.amalitech.training.cannery.tally.ParallelTallyProcessor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExpectedTallyCalculatorTest {

    @TempDir
    Path dataDirectory;

    @Test
    void independentCalculationsMatchLineTotalsHeldCasesAndWarnings() throws Exception {
        Files.writeString(
                dataDirectory.resolve("shift-1.log"),
                "LINE_A,S-1,STANDARD,10\n"
                        + "LINE_A,H-1,QUALITY_HOLD,4\n"
        );
        Files.writeString(
                dataDirectory.resolve("shift-2.log"),
                "LINE_B,S-2,STANDARD,7\n"
                        + "LINE_A,S-3,STANDARD,3\n"
                        + "LINE_B,H-2,QUALITY_HOLD,6\n"
        );
        ExpectedTallyCalculator calculator =
                new ExpectedTallyCalculator(new ShiftLogReader(new ShiftRecordParser()));
        ParallelTallyProcessor parallelCalculator =
                new ParallelTallyProcessor(new ShiftLogReader(new ShiftRecordParser()));

        TallyResult result = calculator.calculate(dataDirectory);
        TallyResult parallelResult = parallelCalculator.tally(dataDirectory, 2);

        assertEquals(Map.of("LINE_A", 13L, "LINE_B", 7L), result.lineTotals());
        assertEquals(10, result.heldCases());
        assertEquals(
                Set.of(
                        "Held: 4 cases on LINE_A, run H-1",
                        "Held: 6 cases on LINE_B, run H-2"
                ),
                result.warningMessages()
        );
        assertEquals(result, parallelResult);
    }
}
