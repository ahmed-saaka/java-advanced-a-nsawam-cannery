package com.amalitech.training.cannery.io;

import com.amalitech.training.cannery.model.ProductionRecord;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class ShiftLogReader {

    private static final AtomicInteger READERS_OPENED = new AtomicInteger();
    private static final AtomicInteger READERS_CLOSED = new AtomicInteger();

    private final ShiftRecordParser parser;

    public ShiftLogReader(ShiftRecordParser parser) {
        this.parser = parser;
    }

    public List<Path> listLogFiles(Path directory) throws IOException {
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "*.log")) {
            for (Path file : stream) {
                files.add(file);
            }
        }
        files.sort(Comparator.naturalOrder());
        return files;
    }

    public List<ProductionRecord> readRecords(Path file) throws IOException {
        List<ProductionRecord> records = new ArrayList<>();
        BufferedReader reader = Files.newBufferedReader(file);
        READERS_OPENED.incrementAndGet();

        try (reader) {
            String line;
            while ((line = reader.readLine()) != null) {
                records.add(parser.parse(line, file));
            }
        } finally {
            READERS_CLOSED.incrementAndGet();
        }

        return records;
    }

    public static int readersOpened() {
        return READERS_OPENED.get();
    }

    public static int readersClosed() {
        return READERS_CLOSED.get();
    }

    public static void resetReaderCounts() {
        READERS_OPENED.set(0);
        READERS_CLOSED.set(0);
    }
}
