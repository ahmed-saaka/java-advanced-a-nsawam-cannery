package com.amalitech.training.cannery.io;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

public class SampleDataGenerator {

    private static final int FILES = 150;
    private static final int RECORDS_PER_FILE = 60;

    public void generate(Path dataDirectory) throws IOException {
        Files.createDirectories(dataDirectory);
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dataDirectory, "*.log")) {
            for (Path file : stream) {
                Files.delete(file);
            }
        }

        Random random = new Random(42);
        long expectedGrand = 0;
        long expectedHeld = 0;
        Set<String> expectedWarnings = new HashSet<>();

        for (int i = 0; i < FILES; i++) {
            StringBuilder contents = new StringBuilder();
            String lineId = "LINE_" + (char) ('A' + (i % 3));
            int shift = i / 3 + 1;

            for (int j = 0; j < RECORDS_PER_FILE; j++) {
                String runId = lineId + "-S" + shift + "-" + (j + 1);
                long cases = 40 + random.nextInt(121);
                if (random.nextInt(12) == 0) {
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
                "Generated " + FILES + " files. Expected: grand total " + expectedGrand
                        + ", held cases " + expectedHeld + ", " + expectedWarnings.size()
                        + " held-run notes."
        );
    }
}
