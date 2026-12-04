package com.amalitech.training.cannery.io;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public class SampleDataGenerator {

    // Preserve the established stress dataset size and per-file workload.
    private static final int NUMBER_OF_GENERATED_FILES = 150;
    private static final int RECORDS_PER_FILE = 60;
    private static final int RANDOM_SEED = 42; // Keeps generated fixtures stable across runs.
    private static final int MIN_CASE_QUANTITY = 40;
    private static final int CASE_QUANTITY_RANGE = 121; // Produces quantities from 40 through 160.
    private static final int HOLD_FREQUENCY_DENOMINATOR = 12; // One in twelve records is held on average.
    private static final List<String> LINE_NAMES = List.of("LINE_A", "LINE_B", "LINE_C");

    public void generate(Path dataDirectory) throws IOException {
        Files.createDirectories(dataDirectory);
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dataDirectory, "*.log")) {
            for (Path file : stream) {
                Files.delete(file);
            }
        }

        Random random = new Random(RANDOM_SEED);
        long expectedGrand = 0;
        long expectedHeld = 0;
        Set<String> expectedWarnings = new HashSet<>();

        for (int i = 0; i < NUMBER_OF_GENERATED_FILES; i++) {
            StringBuilder contents = new StringBuilder();
            String lineId = LINE_NAMES.get(i % LINE_NAMES.size());
            int shift = i / LINE_NAMES.size() + 1;

            for (int j = 0; j < RECORDS_PER_FILE; j++) {
                String runId = lineId + "-S" + shift + "-" + (j + 1);
                long cases = MIN_CASE_QUANTITY + random.nextInt(CASE_QUANTITY_RANGE);
                if (random.nextInt(HOLD_FREQUENCY_DENOMINATOR) == 0) {
                    contents.append(lineId).append(',').append(runId)
                            .append(",QUALITY_HOLD,").append(cases).append('\n');
                    expectedHeld += cases;
                    expectedWarnings.add(
                            "Held: " + cases + " cases on " + lineId + ", run " + runId
                    );
                } else {
                    contents.append(lineId).append(',').append(runId)
                            .append(",STANDARD,").append(cases).append('\n');
                    expectedGrand += cases;
                }
            }

            Files.writeString(
                    dataDirectory.resolve(String.format("%s_shift%02d.log", lineId, shift)),
                    contents.toString()
            );
        }

        Files.writeString(
                dataDirectory.resolve("EXPECTED.txt"),
                expectedGrand + "," + expectedHeld + "," + expectedWarnings.size() + "\n"
        );
        System.out.println(
                "Generated " + NUMBER_OF_GENERATED_FILES
                        + " files. Expected: grand total " + expectedGrand
                        + ", held cases " + expectedHeld + ", " + expectedWarnings.size()
                        + " held-run notes."
        );
    }
}
