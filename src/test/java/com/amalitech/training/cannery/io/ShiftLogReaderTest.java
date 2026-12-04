package com.amalitech.training.cannery.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShiftLogReaderTest {

    @TempDir
    Path tempDirectory;

    private final ShiftLogReader reader = new ShiftLogReader(new ShiftRecordParser());

    @Test
    void closesReaderAfterNormalRead() throws IOException {
        Path file = tempDirectory.resolve("normal.log");
        Files.writeString(file, "LINE_A,S-1,STANDARD,4\n");
        int openedBefore = ShiftLogReader.readersOpened();
        int closedBefore = ShiftLogReader.readersClosed();

        assertEquals(1, reader.readRecords(file).size());

        assertEquals(openedBefore + 1, ShiftLogReader.readersOpened());
        assertEquals(closedBefore + 1, ShiftLogReader.readersClosed());
    }

    @Test
    void closesReaderWhenParsingFails() throws IOException {
        Path file = tempDirectory.resolve("malformed.log");
        Files.writeString(file, "not,a,valid,record,shape\n");
        int openedBefore = ShiftLogReader.readersOpened();
        int closedBefore = ShiftLogReader.readersClosed();

        IOException exception = assertThrows(IOException.class, () -> reader.readRecords(file));

        assertTrue(exception.getMessage().contains(file.toString()));
        assertEquals(openedBefore + 1, ShiftLogReader.readersOpened());
        assertEquals(closedBefore + 1, ShiftLogReader.readersClosed());
    }
}
