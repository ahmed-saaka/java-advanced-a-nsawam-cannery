package com.amalitech.training.cannery.tally;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.amalitech.training.cannery.io.ShiftLogReader;
import com.amalitech.training.cannery.io.ShiftRecordParser;
import com.amalitech.training.cannery.model.ProductionRecord;
import com.amalitech.training.cannery.model.TallyResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
        int openedBefore = ShiftLogReader.readersOpened();
        int closedBefore = ShiftLogReader.readersClosed();
        ParallelTallyProcessor processor =
                new ParallelTallyProcessor(new ShiftLogReader(parser));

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
        assertEqualsReaderCounts(openedBefore, closedBefore);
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
        int openedBefore = ShiftLogReader.readersOpened();
        int closedBefore = ShiftLogReader.readersClosed();
        ParallelTallyProcessor processor =
                new ParallelTallyProcessor(new ShiftLogReader(blockingParser));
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
            assertEqualsReaderCounts(openedBefore, closedBefore);
        } finally {
            releaseParser.countDown();
            caller.shutdownNow();
            assertTrue(caller.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    private static void assertEqualsReaderCounts(int openedBefore, int closedBefore) {
        assertEquals(openedBefore + 1, ShiftLogReader.readersOpened());
        assertEquals(closedBefore + 1, ShiftLogReader.readersClosed());
    }
}
