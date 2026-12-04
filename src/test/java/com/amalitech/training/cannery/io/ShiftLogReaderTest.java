package com.amalitech.training.cannery.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.MalformedInputException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShiftLogReaderTest {

    @TempDir
    Path tempDirectory;

    @Test
    void closesReaderAfterNormalRead() throws IOException {
        Path file = tempDirectory.resolve("normal.log");
        Files.writeString(file, "LINE_A,S-1,STANDARD,4\n");
        ReaderMetrics metrics = new ReaderMetrics();
        ShiftLogReader reader = new ShiftLogReader(new ShiftRecordParser(), metrics);

        assertEquals(1, reader.readRecords(file).size());

        assertEquals(new ReaderMetrics.Snapshot(1, 1), metrics.snapshot());
    }

    @Test
    void closesReaderWhenParsingFails() throws IOException {
        Path file = tempDirectory.resolve("malformed.log");
        Files.writeString(file, "not,a,valid,record,shape\n");
        ReaderMetrics metrics = new ReaderMetrics();
        ShiftLogReader reader = new ShiftLogReader(new ShiftRecordParser(), metrics);

        IOException exception = assertThrows(IOException.class, () -> reader.readRecords(file));

        assertTrue(exception.getMessage().contains(file.toString()));
        assertEquals(new ReaderMetrics.Snapshot(1, 1), metrics.snapshot());
    }

    @Test
    void closesReaderWhenUtf8DecodingFails() throws IOException {
        Path file = tempDirectory.resolve("invalid-utf8.log");
        Files.write(file, new byte[] {(byte) 0xC3, 0x28});
        ReaderMetrics metrics = new ReaderMetrics();
        ShiftLogReader reader = new ShiftLogReader(new ShiftRecordParser(), metrics);

        IOException exception = assertThrows(IOException.class, () -> reader.readRecords(file));

        assertInstanceOf(MalformedInputException.class, exception);
        assertEquals(new ReaderMetrics.Snapshot(1, 1), metrics.snapshot());
    }

    @Test
    void doesNotCountReaderWhenOpeningFails() {
        ReaderMetrics metrics = new ReaderMetrics();
        ShiftLogReader reader = new ShiftLogReader(new ShiftRecordParser(), metrics);

        assertThrows(
                IOException.class,
                () -> reader.readRecords(tempDirectory.resolve("missing.log"))
        );

        assertEquals(new ReaderMetrics.Snapshot(0, 0), metrics.snapshot());
    }

    @Test
    void metricsAreIsolatedBetweenReaders() throws IOException {
        Path file = tempDirectory.resolve("normal.log");
        Files.writeString(file, "LINE_A,S-1,STANDARD,4\n");
        ReaderMetrics firstMetrics = new ReaderMetrics();
        ReaderMetrics secondMetrics = new ReaderMetrics();
        ShiftLogReader firstReader = new ShiftLogReader(new ShiftRecordParser(), firstMetrics);
        ShiftLogReader secondReader = new ShiftLogReader(new ShiftRecordParser(), secondMetrics);

        firstReader.readRecords(file);
        secondReader.readRecords(file);

        assertEquals(new ReaderMetrics.Snapshot(1, 1), firstMetrics.snapshot());
        assertEquals(new ReaderMetrics.Snapshot(1, 1), secondMetrics.snapshot());
    }
}
