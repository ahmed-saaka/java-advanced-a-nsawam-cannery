package com.amalitech.training.cannery.tally;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.amalitech.training.cannery.model.ProductionRecord;
import com.amalitech.training.cannery.model.RecordType;
import com.amalitech.training.cannery.model.TallyResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.Test;

class TallyAccumulatorTest {

    @Test
    void standardRecordUpdatesItsProductionLineTotal() {
        TallyAccumulator accumulator = new TallyAccumulator();

        accumulator.add(new ProductionRecord("LINE_A", "S-1", RecordType.STANDARD, 12));

        assertEquals(Map.of("LINE_A", 12L), accumulator.snapshot().lineTotals());
    }

    @Test
    void standardRecordsForTheSameLineAccumulate() {
        TallyAccumulator accumulator = new TallyAccumulator();

        accumulator.add(new ProductionRecord("LINE_A", "S-1", RecordType.STANDARD, 12));
        accumulator.add(new ProductionRecord("LINE_A", "S-2", RecordType.STANDARD, 8));

        assertEquals(Map.of("LINE_A", 20L), accumulator.snapshot().lineTotals());
    }

    @Test
    void qualityHoldRecordsIncreaseHeldCases() {
        TallyAccumulator accumulator = new TallyAccumulator();

        accumulator.add(new ProductionRecord("LINE_A", "H-1", RecordType.QUALITY_HOLD, 7));

        assertEquals(7, accumulator.snapshot().heldCases());
    }

    @Test
    void qualityHoldRecordsProduceTheExpectedWarning() {
        TallyAccumulator accumulator = new TallyAccumulator();

        accumulator.add(new ProductionRecord("LINE_A", "H-1", RecordType.QUALITY_HOLD, 7));

        assertEquals(
                Set.of("Held: 7 cases on LINE_A, run H-1"),
                accumulator.snapshot().warningMessages()
        );
    }

    @Test
    void standardRecordsDoNotIncreaseHeldCases() {
        TallyAccumulator accumulator = new TallyAccumulator();

        accumulator.add(new ProductionRecord("LINE_A", "S-1", RecordType.STANDARD, 12));

        assertEquals(0, accumulator.snapshot().heldCases());
    }

    @Test
    void concurrentUpdatesPreserveAllTotalsAndWarnings() throws Exception {
        TallyAccumulator accumulator = new TallyAccumulator();
        ExecutorService executor = Executors.newFixedThreadPool(16);
        List<Future<?>> futures = new ArrayList<>();

        try {
            for (int worker = 0; worker < 16; worker++) {
                int workerId = worker;
                futures.add(executor.submit(() -> {
                    for (int record = 0; record < 1_000; record++) {
                        accumulator.add(new ProductionRecord(
                                "LINE_A",
                                "S-" + workerId + "-" + record,
                                RecordType.STANDARD,
                                10
                        ));
                        accumulator.add(new ProductionRecord(
                                "LINE_A",
                                "H-" + workerId + "-" + record,
                                RecordType.QUALITY_HOLD,
                                5
                        ));
                    }
                }));
            }

            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
            for (Future<?> future : futures) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    throw new TimeoutException("Concurrent tally test exceeded 30 seconds.");
                }
                future.get(remaining, TimeUnit.NANOSECONDS);
            }
        } finally {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                    assertTrue(
                            executor.awaitTermination(10, TimeUnit.SECONDS),
                            "Executor did not terminate after shutdownNow."
                    );
                }
            } catch (InterruptedException ex) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
                throw ex;
            }
        }

        TallyResult result = accumulator.snapshot();
        assertEquals(Map.of("LINE_A", 160_000L), result.lineTotals());
        assertEquals(80_000L, result.heldCases());
        assertEquals(16_000, result.warningMessages().size());
    }

    @Test
    void snapshotsRemainIsolatedAndUnmodifiable() {
        TallyAccumulator accumulator = new TallyAccumulator();
        accumulator.add(new ProductionRecord("LINE_A", "S-1", RecordType.STANDARD, 10));
        accumulator.add(new ProductionRecord("LINE_A", "H-1", RecordType.QUALITY_HOLD, 4));
        TallyResult earlierSnapshot = accumulator.snapshot();

        accumulator.add(new ProductionRecord("LINE_A", "S-2", RecordType.STANDARD, 20));
        accumulator.add(new ProductionRecord("LINE_A", "H-2", RecordType.QUALITY_HOLD, 6));

        assertEquals(Map.of("LINE_A", 10L), earlierSnapshot.lineTotals());
        assertEquals(4L, earlierSnapshot.heldCases());
        assertEquals(
                Set.of("Held: 4 cases on LINE_A, run H-1"),
                earlierSnapshot.warningMessages()
        );
        assertEquals(
                Map.of("LINE_A", 30L),
                accumulator.snapshot().lineTotals()
        );
        assertEquals(10L, accumulator.snapshot().heldCases());
        assertThrows(
                UnsupportedOperationException.class,
                () -> earlierSnapshot.lineTotals().put("LINE_B", 1L)
        );
        assertThrows(
                UnsupportedOperationException.class,
                () -> earlierSnapshot.warningMessages().add("another warning")
        );
    }
}
