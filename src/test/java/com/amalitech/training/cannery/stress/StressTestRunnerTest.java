package com.amalitech.training.cannery.stress;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.amalitech.training.cannery.io.ReaderMetrics;
import com.amalitech.training.cannery.io.ShiftLogReader;
import com.amalitech.training.cannery.io.ShiftRecordParser;
import com.amalitech.training.cannery.model.TallyResult;
import com.amalitech.training.cannery.tally.ParallelTallyProcessor;
import com.amalitech.training.cannery.validation.ExpectedTallyCalculator;
import com.amalitech.training.cannery.validation.TallyValidator;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class StressTestRunnerTest {

    @TempDir
    Path dataDirectory;

    @Test
    void reportsBoundedFailureStackTracesAndPreservesSummaryCounts() throws Exception {
        Files.writeString(dataDirectory.resolve("shift.log"), "LINE_A,S-1,STANDARD,5\n");
        Files.writeString(dataDirectory.resolve("EXPECTED.txt"), "5,0,0\n");
        ReaderMetrics metrics = new ReaderMetrics();
        ShiftLogReader logReader = new ShiftLogReader(new ShiftRecordParser(), metrics);
        ParallelTallyProcessor failingProcessor = new ParallelTallyProcessor(logReader) {
            @Override
            public TallyResult tally(Path ignored, int threads) throws Exception {
                throw new IOException("injected stress failure");
            }
        };
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        String newline = System.lineSeparator();

        try (
                PrintStream capturedOutput = new PrintStream(output, true, StandardCharsets.UTF_8);
                PrintStream capturedError = new PrintStream(error, true, StandardCharsets.UTF_8)
        ) {
            new StressTestRunner(
                    failingProcessor,
                    new ExpectedTallyCalculator(logReader),
                    new TallyValidator(),
                    metrics,
                    capturedOutput,
                    capturedError
            ).run(dataDirectory, 7, 2);
        }

        String outputText = output.toString(StandardCharsets.UTF_8);
        String errorText = error.toString(StandardCharsets.UTF_8);
        assertEquals(
                "--- 7 runs on 2 threads: 0 wrong, 7 failed, 0 correct" + newline
                        + "--- log readers opened: 0, close attempts: 0" + newline,
                outputText
        );
        assertEquals(3, occurrences(errorText, "java.io.IOException: injected stress failure"));
        assertTrue(errorText.contains("run 0: FAILED"));
        assertTrue(errorText.contains("run 1: FAILED"));
        assertTrue(errorText.contains("run 2: FAILED"));
        assertTrue(errorText.contains("StressTestRunnerTest"));
        assertTrue(errorText.contains("--- 4 additional failure details omitted"));
    }

    private static int occurrences(String text, String value) {
        return (text.length() - text.replace(value, "").length()) / value.length();
    }
}
