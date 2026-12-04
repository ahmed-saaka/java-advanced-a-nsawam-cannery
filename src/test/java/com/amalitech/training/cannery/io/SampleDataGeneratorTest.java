package com.amalitech.training.cannery.io;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SampleDataGeneratorTest {

    @TempDir
    Path dataDirectory;

    @Test
    void generatesTheSameFilesContentsAndExpectedTotals() throws Exception {
        new SampleDataGenerator().generate(dataDirectory);

        try (var files = Files.list(dataDirectory)) {
            assertEquals(
                    150,
                    files.filter(file -> file.getFileName().toString().endsWith(".log")).count()
            );
        }
        assertEquals("822257,73815,740\n", Files.readString(dataDirectory.resolve("EXPECTED.txt")));
        assertEquals(
                List.of(
                        "LINE_A,LINE_A-S1-1,STANDARD,157",
                        "LINE_A,LINE_A-S1-2,STANDARD,136",
                        "LINE_A,LINE_A-S1-3,STANDARD,120",
                        "LINE_A,LINE_A-S1-4,STANDARD,52",
                        "LINE_A,LINE_A-S1-5,STANDARD,50"
                ),
                Files.readAllLines(dataDirectory.resolve("LINE_A_shift01.log")).subList(0, 5)
        );
        assertEquals(
                List.of(
                        "LINE_B,LINE_B-S1-1,QUALITY_HOLD,56",
                        "LINE_B,LINE_B-S1-2,STANDARD,130",
                        "LINE_B,LINE_B-S1-3,QUALITY_HOLD,154",
                        "LINE_B,LINE_B-S1-4,STANDARD,98",
                        "LINE_B,LINE_B-S1-5,STANDARD,80"
                ),
                Files.readAllLines(dataDirectory.resolve("LINE_B_shift01.log")).subList(0, 5)
        );
        assertEquals(
                "f83914cba9bda09b6c554afdc63cb50bea8f23d0b73ff7c3b363b17e7236bdb3",
                generatedFilesDigest()
        );
    }

    private String generatedFilesDigest() throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var files = Files.list(dataDirectory)) {
            for (Path file : files.sorted(Comparator.comparing(
                    path -> path.getFileName().toString()
            )).toList()) {
                digest.update(file.getFileName().toString().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                digest.update(Files.readAllBytes(file));
                digest.update((byte) 0);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
