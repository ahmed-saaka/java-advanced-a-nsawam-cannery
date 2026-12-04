package com.amalitech.training.cannery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

@ResourceLock(Resources.SYSTEM_PROPERTIES)
class BatchTallyTest {

    @TempDir
    Path tempDirectory;

    @Test
    void unknownCommandReturnsNonzeroStatusAndUsage() throws Exception {
        Invocation invocation = invoke(tempDirectory.resolve("unused"), "unknown");

        assertEquals(2, invocation.exitCode());
        assertTrue(invocation.error().contains("Unknown command 'unknown'."));
        assertTrue(invocation.error().contains("Usage: BatchTally"));
        assertEquals("", invocation.output());
    }

    @Test
    void invalidStressCountReturnsNonzeroStatusAndHelpfulUsage() throws Exception {
        Invocation invocation = invoke(tempDirectory.resolve("unused"), "stress", "many");

        assertEquals(2, invocation.exitCode());
        assertTrue(invocation.error().contains("Invalid run count 'many'."));
        assertTrue(invocation.error().contains("Usage: BatchTally"));
    }

    @Test
    void noArgumentsRunsNormallyUsingOverridePathWithSpaces() throws Exception {
        Path dataDirectory = tempDirectory.resolve("input directory with spaces");
        Files.createDirectories(dataDirectory);
        Files.writeString(
                dataDirectory.resolve("shift one.log"),
                "LINE_A,S-1,STANDARD,5\n"
        );

        Invocation invocation = invoke(dataDirectory);

        assertEquals(0, invocation.exitCode());
        assertEquals("", invocation.error());
        String newline = System.lineSeparator();
        assertEquals(
                String.join(
                        newline,
                        "Shippable cases per line:",
                        "  LINE_A: 5",
                        "Held cases: 0 (0 held runs)",
                        "Grand shippable total: 5"
                ) + newline,
                invocation.output()
        );
    }

    @Test
    void validStressInvocationKeepsItsSummaryAndUsesInjectedStreams() throws Exception {
        Path dataDirectory = createValidDataDirectory("stress data with spaces");

        Invocation invocation = invoke(dataDirectory, "stress", "1", "1");

        assertEquals(0, invocation.exitCode());
        assertEquals("", invocation.error());
        assertTrue(invocation.output().contains(
                "--- 1 runs on 1 threads: 0 wrong, 0 failed, 1 correct"
        ));
        assertTrue(invocation.output().contains(
                "--- log readers opened: 1, close attempts: 1"
        ));
    }

    @Test
    void validGenerateInvocationWritesToTheOverriddenDirectory() throws Exception {
        Path dataDirectory = tempDirectory.resolve("generated data with spaces");

        Invocation invocation = invoke(dataDirectory, "generate");

        assertEquals(0, invocation.exitCode());
        assertEquals("", invocation.error());
        assertEquals(
                "822257,73815,740\n",
                Files.readString(dataDirectory.resolve("EXPECTED.txt"))
        );
    }

    @Test
    void invalidDataDirectoryReturnsNonzeroStatusAndUsage() throws Exception {
        Invocation invocation = invokeWithDirectoryValue(
                "bad" + (char) 0 + "path",
                new String[]{"run"}
        );

        assertEquals(2, invocation.exitCode());
        assertTrue(invocation.error().contains("Invalid -D" + BatchTally.DATA_DIRECTORY_PROPERTY));
        assertTrue(invocation.error().contains("Usage: BatchTally"));
    }

    private Path createValidDataDirectory(String name) throws Exception {
        Path dataDirectory = tempDirectory.resolve(name);
        Files.createDirectories(dataDirectory);
        Files.writeString(dataDirectory.resolve("shift one.log"), "LINE_A,S-1,STANDARD,5\n");
        Files.writeString(dataDirectory.resolve("EXPECTED.txt"), "5,0,0\n");
        return dataDirectory;
    }

    private Invocation invoke(Path dataDirectory, String... arguments) throws Exception {
        return invokeWithDirectoryValue(dataDirectory.toString(), arguments);
    }

    private Invocation invokeWithDirectoryValue(String dataDirectory, String[] arguments)
            throws Exception {
        String previousValue = System.getProperty(BatchTally.DATA_DIRECTORY_PROPERTY);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ByteArrayOutputStream error = new ByteArrayOutputStream();
        int exitCode;
        try {
            System.setProperty(BatchTally.DATA_DIRECTORY_PROPERTY, dataDirectory);
            try (
                    PrintStream capturedOutput =
                            new PrintStream(output, true, StandardCharsets.UTF_8);
                    PrintStream capturedError =
                            new PrintStream(error, true, StandardCharsets.UTF_8)
            ) {
                exitCode = BatchTally.run(arguments, capturedOutput, capturedError);
            }
        } finally {
            if (previousValue == null) {
                System.clearProperty(BatchTally.DATA_DIRECTORY_PROPERTY);
            } else {
                System.setProperty(BatchTally.DATA_DIRECTORY_PROPERTY, previousValue);
            }
        }
        return new Invocation(
                exitCode,
                output.toString(StandardCharsets.UTF_8),
                error.toString(StandardCharsets.UTF_8)
        );
    }

    private record Invocation(int exitCode, String output, String error) {
    }
}
