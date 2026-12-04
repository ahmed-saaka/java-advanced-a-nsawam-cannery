package com.amalitech.training.cannery.report;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.amalitech.training.cannery.model.TallyResult;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TallyReporterTest {

    @Test
    void printsCurrentReportWithStableLabelsOrderAndFormatting() {
        TallyResult result = new TallyResult(
                Map.of("LINE_B", 32L, "LINE_A", 18L),
                5,
                Set.of("Held: 5 cases on LINE_A, run H-1")
        );
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        try (PrintStream capturedOutput = new PrintStream(output, true, StandardCharsets.UTF_8)) {
            new TallyReporter(capturedOutput).print(result);
        }

        String newline = System.lineSeparator();
        String expected = String.join(
                newline,
                "Shippable cases per line:",
                "  LINE_A: 18",
                "  LINE_B: 32",
                "Held cases: 5 (1 held runs)",
                "Grand shippable total: 50"
        ) + newline;
        assertEquals(expected, output.toString(StandardCharsets.UTF_8));
    }
}
