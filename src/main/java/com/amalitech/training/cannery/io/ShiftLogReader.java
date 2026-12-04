package com.amalitech.training.cannery.io;

import com.amalitech.training.cannery.model.ProductionRecord;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class ShiftLogReader {

    private final ShiftRecordParser parser;
    private final ReaderMetrics metrics;

    public ShiftLogReader(ShiftRecordParser parser) {
        this(parser, new ReaderMetrics());
    }

    public ShiftLogReader(ShiftRecordParser parser, ReaderMetrics metrics) {
        this.parser = parser;
        this.metrics = metrics;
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
        boolean opened = false;
        try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            metrics.recordSuccessfulOpen();
            opened = true;
            String line;
            while ((line = reader.readLine()) != null) {
                records.add(parser.parse(line, file));
            }
        } finally {
            if (opened) {
                metrics.recordCloseAttempt();
            }
        }

        return records;
    }
}
