package com.amalitech.training.cannery.tally;

import com.amalitech.training.cannery.io.ShiftLogReader;
import com.amalitech.training.cannery.model.ProductionRecord;
import com.amalitech.training.cannery.model.TallyResult;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class ParallelTallyProcessor {

    private final ShiftLogReader logReader;

    public ParallelTallyProcessor(ShiftLogReader logReader) {
        this.logReader = logReader;
    }

    public TallyResult tally(Path dataDirectory, int threads) throws Exception {
        TallyAccumulator accumulator = new TallyAccumulator();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<?>> futures = new ArrayList<>();

        try {
            for (Path file : logReader.listLogFiles(dataDirectory)) {
                Future<?> future = pool.submit(() -> {
                    for (ProductionRecord record : logReader.readRecords(file)) {
                        accumulator.add(record);
                    }
                    return null;
                });
                futures.add(future);
            }

            pool.shutdown();
            boolean finished = pool.awaitTermination(1, TimeUnit.MINUTES);
            if (!finished) {
                throw new TimeoutException("Batch processing exceeded the one-minute time limit.");
            }

            for (Future<?> future : futures) {
                future.get();
            }
        } catch (Exception failure) {
            pool.shutdownNow();

            boolean terminationWaitCompleted = false;
            boolean terminated = false;
            try {
                terminated = pool.awaitTermination(30, TimeUnit.SECONDS);
                terminationWaitCompleted = true;
            } catch (InterruptedException cleanupInterrupted) {
                if (failure instanceof InterruptedException) {
                    failure.addSuppressed(cleanupInterrupted);
                } else {
                    cleanupInterrupted.addSuppressed(failure);
                    Thread.currentThread().interrupt();
                    throw cleanupInterrupted;
                }
            }

            if (terminationWaitCompleted && !terminated) {
                TimeoutException cleanupFailure = new TimeoutException(
                        "Executor did not terminate within 30 seconds after cancellation."
                );
                if (failure instanceof InterruptedException) {
                    failure.addSuppressed(cleanupFailure);
                } else {
                    cleanupFailure.addSuppressed(failure);
                    failure = cleanupFailure;
                }
            }

            if (failure instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            throw failure;
        } finally {
            if (!pool.isTerminated()) {
                pool.shutdownNow();
            }
        }

        return accumulator.snapshot();
    }
}
