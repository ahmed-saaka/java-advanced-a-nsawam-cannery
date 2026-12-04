package com.amalitech.training.cannery.io;

import java.util.concurrent.atomic.AtomicLong;

public final class ReaderMetrics {

    private final AtomicLong successfullyOpenedReaders = new AtomicLong();
    private final AtomicLong closeAttempts = new AtomicLong();

    void recordSuccessfulOpen() {
        successfullyOpenedReaders.incrementAndGet();
    }

    void recordCloseAttempt() {
        closeAttempts.incrementAndGet();
    }

    public Snapshot snapshot() {
        return new Snapshot(successfullyOpenedReaders.get(), closeAttempts.get());
    }

    public record Snapshot(long successfullyOpenedReaders, long closeAttempts) {
    }
}
