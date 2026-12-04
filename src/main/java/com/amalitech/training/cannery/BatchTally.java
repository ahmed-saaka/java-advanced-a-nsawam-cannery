package com.amalitech.training.cannery;

import com.amalitech.training.cannery.io.ReaderMetrics;
import com.amalitech.training.cannery.io.SampleDataGenerator;
import com.amalitech.training.cannery.io.ShiftLogReader;
import com.amalitech.training.cannery.io.ShiftRecordParser;
import com.amalitech.training.cannery.report.TallyReporter;
import com.amalitech.training.cannery.stress.StressTestRunner;
import com.amalitech.training.cannery.tally.ParallelTallyProcessor;
import com.amalitech.training.cannery.validation.ExpectedTallyCalculator;
import com.amalitech.training.cannery.validation.TallyValidator;
import java.io.PrintStream;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

public class BatchTally {

    static final String DATA_DIRECTORY_PROPERTY = "cannery.data.dir";
    private static final Path DEFAULT_DATA_DIRECTORY = Path.of("data");
    private static final int DEFAULT_RUN_THREAD_COUNT = 8;
    private static final int DEFAULT_STRESS_RUN_COUNT = 200;
    private static final int DEFAULT_STRESS_THREAD_COUNT = 16;
    private static final int USAGE_ERROR_EXIT_CODE = 2;
    private static final String USAGE = "Usage: BatchTally [run | generate | stress [runs [threads]]]"
            + System.lineSeparator()
            + "Data directory: set -D" + DATA_DIRECTORY_PROPERTY
            + "=<path> (default: data).";

    public static void main(String[] args) throws Exception {
        int exitCode = run(args, System.out, System.err);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args, PrintStream output, PrintStream error) throws Exception {
        String command = args.length == 0 ? "run" : args[0];
        if (command == null) {
            return usageError(error, "Command must not be empty.");
        }
        if (!command.equals("run") && !command.equals("stress") && !command.equals("generate")) {
            return usageError(error, "Unknown command '" + command + "'.");
        }
        if (command.equals("run") && args.length > 1) {
            return usageError(error, "The run command does not accept arguments.");
        }
        if (command.equals("generate") && args.length > 1) {
            return usageError(error, "The generate command does not accept arguments.");
        }
        if (command.equals("stress") && args.length > 3) {
            return usageError(error, "The stress command accepts at most runs and threads.");
        }

        int runs = DEFAULT_STRESS_RUN_COUNT;
        int stressThreads = DEFAULT_STRESS_THREAD_COUNT;
        if (command.equals("stress")) {
            try {
                if (args.length > 1) {
                    runs = parsePositiveInteger(args[1], "run count");
                }
                if (args.length > 2) {
                    stressThreads = parsePositiveInteger(args[2], "thread count");
                }
            } catch (IllegalArgumentException ex) {
                return usageError(error, ex.getMessage());
            }
        }

        Path dataDirectory;
        try {
            dataDirectory = resolveDataDirectory();
        } catch (InvalidPathException ex) {
            return usageError(
                    error,
                    "Invalid -D" + DATA_DIRECTORY_PROPERTY + " path: " + ex.getReason()
            );
        }

        ReaderMetrics readerMetrics = new ReaderMetrics();
        ShiftLogReader logReader = new ShiftLogReader(new ShiftRecordParser(), readerMetrics);

        switch (command) {
            case "generate" -> new SampleDataGenerator().generate(dataDirectory);
            case "stress" -> new StressTestRunner(
                    new ParallelTallyProcessor(logReader),
                    new ExpectedTallyCalculator(logReader),
                    new TallyValidator(),
                    readerMetrics,
                    output,
                    error
            ).run(dataDirectory, runs, stressThreads);
            case "run" -> {
                var result = new ParallelTallyProcessor(logReader)
                        .tally(dataDirectory, DEFAULT_RUN_THREAD_COUNT);
                new TallyReporter(output).print(result);
            }
            default -> throw new IllegalStateException("Validated command became unsupported.");
        }
        return 0;
    }

    private static Path resolveDataDirectory() {
        String configuredPath = System.getProperty(
                DATA_DIRECTORY_PROPERTY,
                DEFAULT_DATA_DIRECTORY.toString()
        );
        if (configuredPath.isBlank()) {
            throw new InvalidPathException(configuredPath, "path must not be blank");
        }
        return Path.of(configuredPath);
    }

    private static int parsePositiveInteger(String value, String name) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed <= 0) {
                throw new IllegalArgumentException(name + " must be greater than zero: " + value);
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(
                    "Invalid " + name + " '" + value + "'. Expected a positive integer."
            );
        }
    }

    private static int usageError(PrintStream error, String message) {
        error.println("Error: " + message);
        error.println(USAGE);
        return USAGE_ERROR_EXIT_CODE;
    }
}
