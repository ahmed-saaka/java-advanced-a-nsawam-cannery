package com.amalitech.training.cannery.tally;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.amalitech.training.cannery.io.ReaderMetrics;
import com.amalitech.training.cannery.io.ShiftLogReader;
import com.amalitech.training.cannery.io.ShiftRecordParser;
import com.amalitech.training.cannery.model.ProductionRecord;
import com.amalitech.training.cannery.model.TallyResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ParallelTallyProcessorTest {

    @TempDir
    Path dataDirectory;

    @Test
    void propagatesWorkerFailureAndTerminatesWorker() throws IOException, InterruptedException {
        Path file = dataDirectory.resolve("malformed.log");
        Files.writeString(file, "not,a,valid,record,shape\n");
        AtomicReference<Thread> workerThread = new AtomicReference<>();
        ShiftRecordParser parser = new ShiftRecordParser() {
            @Override
            public ProductionRecord parse(String line, Path source) throws IOException {
                workerThread.set(Thread.currentThread());
                return super.parse(line, source);
            }
        };
        ReaderMetrics metrics = new ReaderMetrics();
        ParallelTallyProcessor processor =
                new ParallelTallyProcessor(new ShiftLogReader(parser, metrics));

        ExecutionException failure = assertThrows(
                ExecutionException.class,
                () -> processor.tally(dataDirectory, 1)
        );

        assertInstanceOf(IOException.class, failure.getCause());
        assertTrue(failure.getCause().getMessage().contains(file.toString()));
        Thread completedWorker = workerThread.get();
        assertNotNull(completedWorker);
        completedWorker.join(TimeUnit.SECONDS.toMillis(5));
        assertFalse(completedWorker.isAlive());
        assertEquals(new ReaderMetrics.Snapshot(1, 1), metrics.snapshot());
    }

    @Test
    void propagatesWorkerFailurePromptlyAndCancelsUnrelatedWork() throws Exception {
        Path failingFile = dataDirectory.resolve("failure.log");
        Path slowFile = dataDirectory.resolve("slow.log");
        Files.writeString(failingFile, "LINE_A,S-1,STANDARD,1\n");
        Files.writeString(slowFile, "LINE_B,S-2,STANDARD,2\n");
        CountDownLatch slowTaskStarted = new CountDownLatch(1);
        CountDownLatch slowTaskInterrupted = new CountDownLatch(1);
        CountDownLatch slowTaskExited = new CountDownLatch(1);
        CountDownLatch releaseSlowTask = new CountDownLatch(1);
        AtomicReference<Thread> processorThread = new AtomicReference<>();
        AtomicReference<Thread> slowWorkerThread = new AtomicReference<>();
        ShiftRecordParser parser = new ShiftRecordParser() {
            @Override
            public ProductionRecord parse(String line, Path source) throws IOException {
                if (source.equals(slowFile)) {
                    slowWorkerThread.set(Thread.currentThread());
                    slowTaskStarted.countDown();
                    try {
                        releaseSlowTask.await();
                    } catch (InterruptedException ex) {
                        slowTaskInterrupted.countDown();
                        Thread.currentThread().interrupt();
                        throw new IOException("Slow worker was cancelled.", ex);
                    } finally {
                        slowTaskExited.countDown();
                    }
                    return super.parse(line, source);
                }

                try {
                    if (!slowTaskStarted.await(5, TimeUnit.SECONDS)) {
                        throw new IOException("Slow worker did not start.");
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Failure worker was interrupted.", ex);
                }
                throw new IOException("Intentional worker failure in " + source);
            }
        };
        ReaderMetrics metrics = new ReaderMetrics();
        ParallelTallyProcessor processor =
                new ParallelTallyProcessor(new ShiftLogReader(parser, metrics));
        ExecutorService caller = Executors.newSingleThreadExecutor();
        Future<TallyResult> result = caller.submit(() -> {
            processorThread.set(Thread.currentThread());
            return processor.tally(dataDirectory, 2);
        });

        try {
            assertTrue(slowTaskStarted.await(5, TimeUnit.SECONDS));

            ExecutionException failure = assertThrows(
                    ExecutionException.class,
                    () -> result.get(5, TimeUnit.SECONDS)
            );
            ExecutionException workerFailure =
                    assertInstanceOf(ExecutionException.class, failure.getCause());
            IOException cause = assertInstanceOf(IOException.class, workerFailure.getCause());

            assertTrue(cause.getMessage().contains(failingFile.toString()));
            assertTrue(slowTaskInterrupted.await(5, TimeUnit.SECONDS));
            assertTrue(slowTaskExited.await(5, TimeUnit.SECONDS));
            Thread completedWorker = slowWorkerThread.get();
            assertNotNull(completedWorker);
            completedWorker.join(TimeUnit.SECONDS.toMillis(5));
            assertFalse(completedWorker.isAlive());
            assertEquals(new ReaderMetrics.Snapshot(2, 2), metrics.snapshot());
        } finally {
            releaseSlowTask.countDown();
            if (!result.isDone() && processorThread.get() != null) {
                processorThread.get().interrupt();
            }
            caller.shutdownNow();
            assertTrue(caller.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void timeoutCancelsWorkersAndTerminatesExecutorThreads() throws Exception {
        Path file = dataDirectory.resolve("blocked.log");
        Files.writeString(file, "LINE_A,S-1,STANDARD,4\n");
        CountDownLatch workerStarted = new CountDownLatch(1);
        CountDownLatch workerInterrupted = new CountDownLatch(1);
        CountDownLatch workerExited = new CountDownLatch(1);
        CountDownLatch releaseWorker = new CountDownLatch(1);
        AtomicReference<Thread> processorThread = new AtomicReference<>();
        AtomicReference<Thread> workerThread = new AtomicReference<>();
        ShiftRecordParser blockingParser = new ShiftRecordParser() {
            @Override
            public ProductionRecord parse(String line, Path source) throws IOException {
                workerThread.set(Thread.currentThread());
                workerStarted.countDown();
                try {
                    releaseWorker.await();
                } catch (InterruptedException ex) {
                    workerInterrupted.countDown();
                    Thread.currentThread().interrupt();
                    throw new IOException("Worker was cancelled after timeout.", ex);
                } finally {
                    workerExited.countDown();
                }
                return super.parse(line, source);
            }
        };
        ReaderMetrics metrics = new ReaderMetrics();
        ParallelTallyProcessor processor = new ParallelTallyProcessor(
                new ShiftLogReader(blockingParser, metrics),
                Duration.ofSeconds(1)
        );
        ExecutorService caller = Executors.newSingleThreadExecutor();
        Future<TallyResult> result = caller.submit(() -> {
            processorThread.set(Thread.currentThread());
            return processor.tally(dataDirectory, 1);
        });

        try {
            assertTrue(workerStarted.await(5, TimeUnit.SECONDS));

            ExecutionException failure = assertThrows(
                    ExecutionException.class,
                    () -> result.get(5, TimeUnit.SECONDS)
            );

            assertInstanceOf(TimeoutException.class, failure.getCause());
            assertTrue(workerInterrupted.await(5, TimeUnit.SECONDS));
            assertTrue(workerExited.await(5, TimeUnit.SECONDS));
            Thread completedWorker = workerThread.get();
            assertNotNull(completedWorker);
            completedWorker.join(TimeUnit.SECONDS.toMillis(5));
            assertFalse(completedWorker.isAlive());
            assertEquals(new ReaderMetrics.Snapshot(1, 1), metrics.snapshot());
        } finally {
            releaseWorker.countDown();
            if (!result.isDone() && processorThread.get() != null) {
                processorThread.get().interrupt();
            }
            caller.shutdownNow();
            assertTrue(caller.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void successfulParallelProcessingPreservesTotalsAndWarnings() throws Exception {
        Files.writeString(
                dataDirectory.resolve("shift-1.log"),
                "LINE_A,S-1,STANDARD,10\n"
                        + "LINE_A,H-1,QUALITY_HOLD,4\n"
        );
        Files.writeString(
                dataDirectory.resolve("shift-2.log"),
                "LINE_B,S-2,STANDARD,7\n"
                        + "LINE_A,S-3,STANDARD,3\n"
                        + "LINE_B,H-2,QUALITY_HOLD,6\n"
        );
        ReaderMetrics metrics = new ReaderMetrics();
        ParallelTallyProcessor processor =
                new ParallelTallyProcessor(new ShiftLogReader(new ShiftRecordParser(), metrics));

        TallyResult result = processor.tally(dataDirectory, 2);

        assertEquals(Map.of("LINE_A", 13L, "LINE_B", 7L), result.lineTotals());
        assertEquals(10L, result.heldCases());
        assertEquals(
                Set.of(
                        "Held: 4 cases on LINE_A, run H-1",
                        "Held: 6 cases on LINE_B, run H-2"
                ),
                result.warningMessages()
        );
        assertEquals(new ReaderMetrics.Snapshot(2, 2), metrics.snapshot());
    }

    @Test
    void propagatesInterruptionRestoresStatusAndStopsWorker() throws Exception {
        Path file = dataDirectory.resolve("blocked.log");
        Files.writeString(file, "LINE_A,S-1,STANDARD,4\n");
        CountDownLatch parserEntered = new CountDownLatch(1);
        CountDownLatch releaseParser = new CountDownLatch(1);
        CountDownLatch parserExited = new CountDownLatch(1);
        AtomicReference<Thread> processingThread = new AtomicReference<>();
        AtomicReference<Thread> workerThread = new AtomicReference<>();
        AtomicBoolean interruptRestored = new AtomicBoolean();
        ShiftRecordParser blockingParser = new ShiftRecordParser() {
            @Override
            public ProductionRecord parse(String line, Path source) throws IOException {
                workerThread.set(Thread.currentThread());
                parserEntered.countDown();
                try {
                    releaseParser.await();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Test parser was interrupted.", ex);
                } finally {
                    parserExited.countDown();
                }
                return super.parse(line, source);
            }
        };
        ReaderMetrics metrics = new ReaderMetrics();
        ParallelTallyProcessor processor =
                new ParallelTallyProcessor(new ShiftLogReader(blockingParser, metrics));
        ExecutorService caller = Executors.newSingleThreadExecutor();

        try {
            Future<TallyResult> result = caller.submit(() -> {
                processingThread.set(Thread.currentThread());
                try {
                    return processor.tally(dataDirectory, 1);
                } finally {
                    interruptRestored.set(Thread.currentThread().isInterrupted());
                }
            });

            assertTrue(parserEntered.await(5, TimeUnit.SECONDS));
            assertNotNull(processingThread.get());
            processingThread.get().interrupt();

            ExecutionException failure = assertThrows(
                    ExecutionException.class,
                    () -> result.get(10, TimeUnit.SECONDS)
            );

            assertInstanceOf(InterruptedException.class, failure.getCause());
            assertTrue(interruptRestored.get());
            assertTrue(parserExited.await(5, TimeUnit.SECONDS));
            Thread completedWorker = workerThread.get();
            assertNotNull(completedWorker);
            completedWorker.join(TimeUnit.SECONDS.toMillis(5));
            assertFalse(completedWorker.isAlive());
            assertEquals(new ReaderMetrics.Snapshot(1, 1), metrics.snapshot());
        } finally {
            releaseParser.countDown();
            caller.shutdownNow();
            assertTrue(caller.awaitTermination(5, TimeUnit.SECONDS));
        }
    }
}
