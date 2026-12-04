package com.amalitech.training.cannery.io;

import com.amalitech.training.cannery.model.ProductionRecord;
import com.amalitech.training.cannery.model.RecordType;
import java.io.IOException;
import java.nio.file.Path;

public class ShiftRecordParser {

    public ProductionRecord parse(String line, Path source) throws IOException {
        String[] parts = line.split(",", -1);
        if (parts.length != 4) {
            throw new IOException("Invalid record in " + source + ": " + line);
        }
        if (parts[0].isBlank()) {
            throw new IOException("Production-line identifier must not be blank in " + source);
        }
        if (parts[1].isBlank()) {
            throw new IOException("Run identifier must not be blank in " + source);
        }

        RecordType type;
        try {
            type = RecordType.valueOf(parts[2]);
        } catch (IllegalArgumentException ex) {
            throw new IOException("Unsupported record type '" + parts[2] + "' in " + source, ex);
        }

        long cases;
        try {
            cases = Long.parseLong(parts[3]);
        } catch (NumberFormatException ex) {
            throw new IOException("Invalid case count in " + source + ": " + parts[3], ex);
        }
        if (cases < 0) {
            throw new IOException(
                    "Case quantity must not be negative in " + source + ": " + parts[3]
            );
        }

        return new ProductionRecord(parts[0], parts[1], type, cases);
    }
}
