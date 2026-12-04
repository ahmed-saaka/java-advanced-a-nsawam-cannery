package com.amalitech.training.cannery.stress;

import com.amalitech.training.cannery.io.ShiftLogReader;
import com.amalitech.training.cannery.model.TallyResult;
import com.amalitech.training.cannery.tally.ParallelTallyProcessor;
import com.amalitech.training.cannery.validation.ExpectedTallyCalculator;
import com.amalitech.training.cannery.validation.TallyValidator;
import java.nio.file.Path;
import java.util.List;

public class StressTestRunner {

    private final ParallelTallyProcessor tallyProcessor;
    private final ExpectedTallyCalculator expectedCalculator;
    private final TallyValidator validator;

    public StressTestRunner(
            ParallelTallyProcessor tallyProcessor,
            ExpectedTallyCalculator expectedCalculator,
            TallyValidator validator
    ) {
        this.tallyProcessor = tallyProcessor;
        this.expectedCalculator = expectedCalculator;
        this.validator = validator;
    }

    public void run(Path dataDirectory, int runs, int threads) throws Exception {
        if (runs <= 0) {
            throw new IllegalArgumentException("runs must be greater than zero: " + runs);
        }
        if (threads <= 0) {
            throw new IllegalArgumentException("threads must be greater than zero: " + threads);
        }

        TallyResult expectedFromLogs = expectedCalculator.calculate(dataDirectory);
        TallyValidator.ExpectedAggregate expectedAggregate =
                validator.readExpectedAggregate(dataDirectory.resolve("EXPECTED.txt"));

        ShiftLogReader.resetReaderCounts();
        int wrong = 0;
        int failed = 0;
        int shown = 0;

        for (int i = 0; i < runs; i++) {
            try {
                TallyResult actual = tallyProcessor.tally(dataDirectory, threads);
                List<String> differences =
                        validator.differences(actual, expectedFromLogs, expectedAggregate);
                if (!differences.isEmpty()) {
                    wrong++;
                    if (shown++ < 10) {
                        System.out.println(
                                "run " + i + ": WRONG - "
                                        + String.join("; ", differences)
                        );
                    }
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw ex;
            } catch (Exception ex) {
                failed++;
                if (shown++ < 10) {
                    System.out.println(
                            "run " + i + ": FAILED - "
                                    + ex.getMessage()
                    );
                }
            }
        }

        System.out.println("--- " + runs + " runs on " + threads + " threads: "
                + wrong + " wrong, " + failed + " failed, " + (runs - wrong - failed) + " correct");
        System.out.println("--- log readers opened: " + ShiftLogReader.readersOpened()
                + ", closed: " + ShiftLogReader.readersClosed());
    }
}
