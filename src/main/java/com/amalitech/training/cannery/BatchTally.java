package com.amalitech.training.cannery;

import com.amalitech.training.cannery.io.SampleDataGenerator;
import com.amalitech.training.cannery.io.ShiftLogReader;
import com.amalitech.training.cannery.io.ShiftRecordParser;
import com.amalitech.training.cannery.report.TallyReporter;
import com.amalitech.training.cannery.stress.StressTestRunner;
import com.amalitech.training.cannery.tally.ParallelTallyProcessor;
import com.amalitech.training.cannery.validation.ExpectedTallyCalculator;
import com.amalitech.training.cannery.validation.TallyValidator;
import java.nio.file.Path;
import java.nio.file.Paths;

public class BatchTally {

    private static final Path DATA = Paths.get("data");

    public static void main(String[] args) throws Exception {
        String command = args.length > 0 ? args[0] : "run";
        ShiftLogReader logReader = new ShiftLogReader(new ShiftRecordParser());

        switch (command) {
            case "generate" -> new SampleDataGenerator().generate(DATA);
            case "stress" -> {
                int runs = args.length > 1 ? Integer.parseInt(args[1]) : 200;
                int threads = args.length > 2 ? Integer.parseInt(args[2]) : 16;
                new StressTestRunner(
                        new ParallelTallyProcessor(logReader),
                        new ExpectedTallyCalculator(logReader),
                        new TallyValidator()
                ).run(DATA, runs, threads);
            }
            case "run" -> {
                var result = new ParallelTallyProcessor(logReader).tally(DATA, 8);
                new TallyReporter().print(result);
            }
            default -> throw new IllegalArgumentException(
                    "Unknown command '" + command + "'. Supported commands: run, stress, generate."
            );
        }
    }
}
