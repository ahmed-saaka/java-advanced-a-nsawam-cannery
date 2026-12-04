import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;

import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

// Nsawam Cannery: nightly production tally.
// Reads the day's shift logs, one file per production line per shift, and totals
// how many cases each line produced. Quality-hold cases are counted apart, because
// held stock cannot be shipped yet. It works most nights. Run "stress" to see the
// trouble the team keeps hitting.
public class BatchTally {

    static final int FILES = 150;
    static final int RECORDS_PER_FILE = 60;
    static final Path DATA = Paths.get("data");

    // Shared tallies.
    final Map<String, Long> totals = new ConcurrentHashMap<>(); // shippable cases per production line
    AtomicLong heldCases = new AtomicLong(0);                   // quality-hold cases, counted apart
    final Set<String> warnings = ConcurrentHashMap.newKeySet(); // one note per held run, for the morning shift

    // Counts every log reader opened and closed. The stress mode reports them.
    static final AtomicInteger READERS_OPENED = new AtomicInteger();
    static final AtomicInteger READERS_CLOSED = new AtomicInteger();

    public static void main(String[] args) throws Exception {
        String cmd = args.length > 0 ? args[0] : "run";
        switch (cmd) {
            case "generate" -> generate();
            case "stress" -> stress(args.length > 1 ? Integer.parseInt(args[1]) : 200,
                                    args.length > 2 ? Integer.parseInt(args[2]) : 16);
            default -> new BatchTally().runOnce();
        }
    }

    // Read one log file and add its records to the shared tallies.
    void processFile(Path f) throws IOException {
        try (BufferedReader r = openLog(f)) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split(",");
                String key = p[0];
                String id = p[1];
                String type = p[2];
                long value = Long.parseLong(p[3]);
                if (type.equals("STANDARD")) {
                    totals.merge(key, value, Long::sum);
                } else if (type.equals("QUALITY_HOLD")) {
                    heldCases.addAndGet(value);
                    addWarning("Held: " + value + " cases on " + key + ", run " + id);
                } else {
                    throw new IOException("Unsupported record type '" + type + "' in " + f);
                }
            }
        }
    }

    void addWarning(String msg) {
        warnings.add(msg);
    }

    long tally(int threads) throws Exception {
        totals.clear();
        heldCases.set(0);
        warnings.clear();

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<?>> futures = new ArrayList<>();

        try {
            // Submit all file-processing tasks
            for (Path f : listData()) {
                Future<?> future = pool.submit(() -> {
                    processFile(f);
                    return null;
                });
                futures.add(future);
            }

            // Stop accepting new tasks
            pool.shutdown();

            // Wait for all submitted tasks, with a time limit
            boolean finished = pool.awaitTermination(1, TimeUnit.MINUTES);
            if (!finished) {
                throw new TimeoutException("Batch processing exceeded the one-minute time limit.");
            }

            // Check every task for worker failures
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

        // Calculate the grand total only after successful processing
        long grand = 0;

        for (long v : totals.values()) {
            grand += v;
        }

        return grand;
    }

    private static ExpectedResults calculateExpectedResults(List<Path> files) throws IOException {
        Map<String, Long> expectedTotals = new HashMap<>();
        Set<String> expectedWarnings = new HashSet<>();
        long expectedHeldCases = 0;

        for (Path f : files) {
            try (BufferedReader reader = Files.newBufferedReader(f)) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String[] parts = line.split(",");
                    String key = parts[0];
                    String id = parts[1];
                    String type = parts[2];
                    long value = Long.parseLong(parts[3]);

                    if (type.equals("STANDARD")) {
                        expectedTotals.merge(key, value, Long::sum);
                    } else if (type.equals("QUALITY_HOLD")) {
                        expectedHeldCases += value;
                        expectedWarnings.add("Held: " + value + " cases on " + key + ", run " + id);
                    } else {
                        throw new IOException("Unsupported record type '" + type + "' in " + f);
                    }
                }
            }
        }

        long expectedGrandTotal = 0;
        for (long value : expectedTotals.values()) {
            expectedGrandTotal += value;
        }

        return new ExpectedResults(
                Map.copyOf(expectedTotals),
                expectedHeldCases,
                Set.copyOf(expectedWarnings),
                expectedGrandTotal
        );
    }

    private record ExpectedResults(
            Map<String, Long> lineTotals,
            long heldCases,
            Set<String> warningMessages,
            long grandTotal
    ) {
    }

    void runOnce() throws Exception {
        long grand = tally(8);
        System.out.println("Shippable cases per line:");
        new TreeMap<>(totals).forEach((k, v) -> System.out.println("  " + k + ": " + v));
        System.out.println("Held cases: " + heldCases.get() + " (" + warnings.size() + " held runs)");
        System.out.println("Grand shippable total: " + grand);
    }

    static BufferedReader openLog(Path f) throws IOException {
        READERS_OPENED.incrementAndGet();
        return new BufferedReader(new FileReader(f.toFile())) {
            @Override
            public void close() throws IOException {
                READERS_CLOSED.incrementAndGet();
                super.close();
            }
        };
    }

    static List<Path> listData() throws IOException {
        List<Path> out = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(DATA, "*.log")) {
            for (Path p : ds) out.add(p);
        }
        out.sort(Comparator.naturalOrder());
        return out;
    }

    // ---------------------------------------------------------------- generate
    static void generate() throws IOException {
        Files.createDirectories(DATA);
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(DATA, "*.log")) {
            for (Path p : ds) Files.delete(p);
        }
        Random rnd = new Random(42);
        long expectedGrand = 0, expectedScalar = 0;
        Set<String> expectedWarnings = new HashSet<>();
        for (int i = 0; i < FILES; i++) {
            StringBuilder sb = new StringBuilder();
            String lineId = "LINE_" + (char) ('A' + (i % 3));
            int shift = i / 3 + 1;
            for (int j = 0; j < RECORDS_PER_FILE; j++) {
                String runId = lineId + "-S" + shift + "-" + (j + 1);
                long cases = 40 + rnd.nextInt(121);
                if (rnd.nextInt(12) == 0) {
                    sb.append(lineId).append(',').append(runId).append(",QUALITY_HOLD,").append(cases).append('\n');
                    expectedScalar += cases;
                    expectedWarnings.add("Held: " + cases + " cases on " + lineId + ", run " + runId);
                } else {
                    sb.append(lineId).append(',').append(runId).append(",STANDARD,").append(cases).append('\n');
                    expectedGrand += cases;
                }
            }
            Files.writeString(DATA.resolve(String.format("%s_shift%02d.log", lineId, shift)), sb.toString());
        }
        Files.writeString(DATA.resolve("EXPECTED.txt"),
                expectedGrand + "," + expectedScalar + "," + expectedWarnings.size() + "\n");
        System.out.println("Generated " + FILES + " files. Expected: grand total " + expectedGrand
                + ", held cases " + expectedScalar + ", " + expectedWarnings.size() + " held-run notes.");
    }

    // ---------------------------------------------------------------- stress
    static void stress(int runs, int threads) throws Exception {
        String[] e = Files.readString(DATA.resolve("EXPECTED.txt")).trim().split(",");
        long expGrand = Long.parseLong(e[0]), expScalar = Long.parseLong(e[1]);
        int expWarnings = Integer.parseInt(e[2]);
        ExpectedResults detailedExpected = calculateExpectedResults(listData());

        READERS_OPENED.set(0);
        READERS_CLOSED.set(0);

        int wrong = 0, failedRuns = 0, shown = 0;

        for (int i = 0; i < runs; i++) {
            BatchTally job = new BatchTally();

            try {
                long grand = job.tally(threads);

                boolean lineTotalsMatch = job.totals.equals(detailedExpected.lineTotals());
                boolean heldCasesMatch = job.heldCases.get() == detailedExpected.heldCases()
                        && job.heldCases.get() == expScalar;
                boolean warningsMatch = job.warnings.equals(detailedExpected.warningMessages())
                        && job.warnings.size() == expWarnings;
                boolean grandTotalMatches = grand == detailedExpected.grandTotal()
                        && grand == expGrand;
                boolean bad = !grandTotalMatches || !lineTotalsMatch
                        || !heldCasesMatch || !warningsMatch;

                if (bad) {
                    wrong++;
                }

                if (bad && shown++ < 10) {
                    System.out.println("run " + i + ": grand " + grand
                            + " (expected " + expGrand + "), held cases "
                            + job.heldCases.get() + " (expected " + expScalar
                            + "), held-run notes " + job.warnings.size()
                            + " (expected " + expWarnings + "), line totals match "
                            + lineTotalsMatch + ", warning contents match " + warningsMatch);
                }

            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw ex;

            } catch (Exception ex) {
                failedRuns++;

                if (shown++ < 10) {
                    System.out.println("run " + i + ": FAILED - " + ex.getMessage());
                }
            }
        }

        System.out.println("--- " + runs + " runs on " + threads + " threads: "
                + wrong + " wrong, " + failedRuns + " failed, "
                + (runs - wrong - failedRuns) + " correct");

        System.out.println("--- log readers opened: " + READERS_OPENED.get()
                + ", closed: " + READERS_CLOSED.get());
    }
}