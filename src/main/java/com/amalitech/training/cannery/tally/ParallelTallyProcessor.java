package com.amalitech.training.cannery.tally;

import com.amalitech.training.cannery.io.ShiftLogReader;
import com.amalitech.training.cannery.model.ProductionRecord;
import com.amalitech.training.cannery.model.TallyResult;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class ParallelTallyProcessor {

    private static final Duration DEFAULT_PROCESSING_TIMEOUT = Duration.ofMinutes(1);
    private static final Duration CLEANUP_TIMEOUT = Duration.ofSeconds(30);

    private final ShiftLogReader logReader;
    private final Duration processingTimeout;

    public ParallelTallyProcessor(ShiftLogReader logReader) {
        this(logReader, DEFAULT_PROCESSING_TIMEOUT);
    }

    public ParallelTallyProcessor(ShiftLogReader logReader, Duration processingTimeout) {
        this.logReader = logReader;
        this.processingTimeout = Objects.requireNonNull(processingTimeout);
        if (processingTimeout.isZero() || processingTimeout.isNegative()) {
            throw new IllegalArgumentException("Processing timeout must be greater than zero.");
        }
    }

    public TallyResult tally(Path dataDirectory, int threads) throws Exception {
        TallyAccumulator accumulator = new TallyAccumulator();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CompletionService<Void> completedTasks = new ExecutorCompletionService<>(pool);
        List<Future<Void>> submittedTasks = new ArrayList<>();

        try {
            for (Path file : logReader.listLogFiles(dataDirectory)) {
                Future<Void> task = completedTasks.submit(() -> {
                    for (ProductionRecord record : logReader.readRecords(file)) {
                        accumulator.add(record);
                    }
                    return null;
                });
                submittedTasks.add(task);
            }

            pool.shutdown();
            long deadline = System.nanoTime() + processingTimeout.toNanos();
            for (int i = 0; i < submittedTasks.size(); i++) {
                long remainingNanos = deadline - System.nanoTime();
                Future<Void> completed = completedTasks.poll(
                        Math.max(0, remainingNanos),
                        TimeUnit.NANOSECONDS
                );
                if (completed == null) {
                    throw new TimeoutException(
                            "Batch processing exceeded the " + processingTimeout + " time limit."
                    );
                }
                completed.get();
            }

            if (!pool.awaitTermination(CLEANUP_TIMEOUT.toNanos(), TimeUnit.NANOSECONDS)) {
                throw new TimeoutException(
                        "Executor did not terminate after all worker tasks completed."
                );
            }
        } catch (InterruptedException failure) {
            awaitCleanup(pool, submittedTasks, failure);
            Thread.currentThread().interrupt();
            throw failure;
        } catch (Exception failure) {
            awaitCleanup(pool, submittedTasks, failure);
            throw failure;
        } catch (Error failure) {
            awaitCleanup(pool, submittedTasks, failure);
            throw failure;
        }

        return accumulator.snapshot();
    }

    private static void awaitCleanup(
            ExecutorService pool,
            List<? extends Future<?>> submittedTasks,
            Throwable primaryFailure
    ) {
        // Cancel outstanding work, interrupt workers, then wait so failures cannot leave readers running.
        for (Future<?> task : submittedTasks) {
            if (!task.isDone()) {
                try {
                    task.cancel(true);
                } catch (RuntimeException cleanupFailure) {
                    primaryFailure.addSuppressed(cleanupFailure);
                }
            }
        }

        try {
            pool.shutdownNow();
        } catch (RuntimeException cleanupFailure) {
            primaryFailure.addSuppressed(cleanupFailure);
        }

        try {
            if (!pool.awaitTermination(CLEANUP_TIMEOUT.toNanos(), TimeUnit.NANOSECONDS)) {
                primaryFailure.addSuppressed(new TimeoutException(
                        "Executor did not terminate within " + CLEANUP_TIMEOUT + " after cancellation."
                ));
            }
        } catch (InterruptedException cleanupInterrupted) {
            primaryFailure.addSuppressed(cleanupInterrupted);
            Thread.currentThread().interrupt();
        }
    }
}
