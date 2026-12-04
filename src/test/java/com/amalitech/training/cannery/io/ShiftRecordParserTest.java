package com.amalitech.training.cannery.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.amalitech.training.cannery.model.ProductionRecord;
import com.amalitech.training.cannery.model.RecordType;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class ShiftRecordParserTest {

    private static final Path SOURCE = Path.of("data", "shift.log");

    private final ShiftRecordParser parser = new ShiftRecordParser();

    @Test
    void parsesStandardRecord() throws IOException {
        ProductionRecord record = parser.parse("LINE_A,S-1,STANDARD,12", SOURCE);

        assertEquals(new ProductionRecord("LINE_A", "S-1", RecordType.STANDARD, 12), record);
    }

    @Test
    void parsesQualityHoldRecord() throws IOException {
        ProductionRecord record = parser.parse("LINE_B,H-1,QUALITY_HOLD,7", SOURCE);

        assertEquals(new ProductionRecord("LINE_B", "H-1", RecordType.QUALITY_HOLD, 7), record);
    }

    @Test
    void rejectsUnsupportedTypeWithSourceContext() {
        IOException exception = assertThrows(
                IOException.class,
                () -> parser.parse("LINE_A,R-1,UNSUPPORTED,12", SOURCE)
        );

        assertTrue(exception.getMessage().contains("UNSUPPORTED"));
        assertTrue(exception.getMessage().contains(SOURCE.toString()));
    }

    @Test
    void rejectsMalformedRecordWithSourceContext() {
        IOException exception = assertThrows(
                IOException.class,
                () -> parser.parse("LINE_A,S-1,STANDARD", SOURCE)
        );

        assertTrue(exception.getMessage().contains(SOURCE.toString()));
    }

    @Test
    void rejectsInvalidCaseCountWithSourceContext() {
        IOException exception = assertThrows(
                IOException.class,
                () -> parser.parse("LINE_A,S-1,STANDARD,not-a-number", SOURCE)
        );

        assertTrue(exception.getMessage().contains("Invalid case count"));
        assertTrue(exception.getMessage().contains(SOURCE.toString()));
    }

    @Test
    void rejectsBlankProductionLineIdentifier() {
        IOException exception = parseFailure(",S-1,STANDARD,12");

        assertTrue(exception.getMessage().contains("Production-line identifier must not be blank"));
        assertSourceContext(exception);
    }

    @Test
    void rejectsWhitespaceOnlyProductionLineIdentifier() {
        IOException exception = parseFailure(" \t ,S-1,STANDARD,12");

        assertTrue(exception.getMessage().contains("Production-line identifier must not be blank"));
        assertSourceContext(exception);
    }

    @Test
    void rejectsBlankRunIdentifier() {
        IOException exception = parseFailure("LINE_A,,STANDARD,12");

        assertTrue(exception.getMessage().contains("Run identifier must not be blank"));
        assertSourceContext(exception);
    }

    @Test
    void rejectsWhitespaceOnlyRunIdentifier() {
        IOException exception = parseFailure("LINE_A, \t ,STANDARD,12");

        assertTrue(exception.getMessage().contains("Run identifier must not be blank"));
        assertSourceContext(exception);
    }

    @Test
    void rejectsNegativeCaseQuantity() {
        IOException exception = parseFailure("LINE_A,S-1,STANDARD,-1");

        assertTrue(exception.getMessage().contains("Case quantity must not be negative"));
        assertSourceContext(exception);
    }

    @Test
    void acceptsZeroCaseQuantity() throws IOException {
        ProductionRecord record = parser.parse("LINE_A,S-1,STANDARD,0", SOURCE);

        assertEquals(new ProductionRecord("LINE_A", "S-1", RecordType.STANDARD, 0), record);
    }

    @Test
    void acceptsPositiveCaseQuantity() throws IOException {
        ProductionRecord record = parser.parse("LINE_A,S-1,STANDARD,1", SOURCE);

        assertEquals(new ProductionRecord("LINE_A", "S-1", RecordType.STANDARD, 1), record);
    }

    private IOException parseFailure(String line) {
        return assertThrows(IOException.class, () -> parser.parse(line, SOURCE));
    }

    private static void assertSourceContext(IOException exception) {
        assertTrue(exception.getMessage().contains(SOURCE.toString()));
    }
}
