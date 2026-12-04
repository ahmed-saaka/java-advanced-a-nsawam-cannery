package com.amalitech.training.cannery.stress;

import com.amalitech.training.cannery.io.ReaderMetrics;
import com.amalitech.training.cannery.model.TallyResult;
import com.amalitech.training.cannery.tally.ParallelTallyProcessor;
import com.amalitech.training.cannery.validation.ExpectedTallyCalculator;
import com.amalitech.training.cannery.validation.TallyValidator;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

public class StressTestRunner {

    private static final int MAX_WRONG_RUN_REPORTS = 10;
    private static final int MAX_DETAILED_FAILURE_REPORTS = 3;

    private final ParallelTallyProcessor tallyProcessor;
    private final ExpectedTallyCalculator expectedCalculator;
    private final TallyValidator validator;
    private final ReaderMetrics readerMetrics;
    private final PrintStream output;
    private final PrintStream error;

    public StressTestRunner(
            ParallelTallyProcessor tallyProcessor,
            ExpectedTallyCalculator expectedCalculator,
            TallyValidator validator,
            ReaderMetrics readerMetrics
    ) {
        this(tallyProcessor, expectedCalculator, validator, readerMetrics, System.out, System.err);
    }

    public StressTestRunner(
            ParallelTallyProcessor tallyProcessor,
            ExpectedTallyCalculator expectedCalculator,
            TallyValidator validator,
            ReaderMetrics readerMetrics,
            PrintStream output,
            PrintStream error
    ) {
        this.tallyProcessor = tallyProcessor;
        this.expectedCalculator = expectedCalculator;
        this.validator = validator;
        this.readerMetrics = readerMetrics;
        this.output = Objects.requireNonNull(output);
        this.error = Objects.requireNonNull(error);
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

        ReaderMetrics.Snapshot metricsBeforeRuns = readerMetrics.snapshot();
        int wrong = 0;
        int failed = 0;
        int wrongReports = 0;
        int detailedFailures = 0;

        for (int i = 0; i < runs; i++) {
            try {
                TallyResult actual = tallyProcessor.tally(dataDirectory, threads);
                List<String> differences =
                        validator.differences(actual, expectedFromLogs, expectedAggregate);
                if (!differences.isEmpty()) {
                    wrong++;
                    if (wrongReports < MAX_WRONG_RUN_REPORTS) {
                        wrongReports++;
                        output.println(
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
                if (detailedFailures < MAX_DETAILED_FAILURE_REPORTS) {
                    detailedFailures++;
                    error.println("run " + i + ": FAILED");
                    ex.printStackTrace(error);
                }
            }
        }

        if (failed > detailedFailures) {
            error.println("--- " + (failed - detailedFailures) + " additional failure details omitted");
        }

        output.println("--- " + runs + " runs on " + threads + " threads: "
                + wrong + " wrong, " + failed + " failed, " + (runs - wrong - failed) + " correct");
        ReaderMetrics.Snapshot metricsAfterRuns = readerMetrics.snapshot();
        output.println("--- log readers opened: "
                + (metricsAfterRuns.successfullyOpenedReaders()
                        - metricsBeforeRuns.successfullyOpenedReaders())
                + ", close attempts: "
                + (metricsAfterRuns.closeAttempts() - metricsBeforeRuns.closeAttempts()));
    }
}
