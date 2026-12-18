package com.xiaofusu.modmind.ai.path;

import java.util.concurrent.atomic.AtomicLong;

/** Low-overhead counters for Layered path diagnosis and performance work. */
public final class LayeredPathMetrics {
    private static final AtomicLong REQUESTS = new AtomicLong();
    private static final AtomicLong CACHE_HITS = new AtomicLong();
    private static final AtomicLong CACHE_STORES = new AtomicLong();
    private static final AtomicLong SNAPSHOTS = new AtomicLong();
    private static final AtomicLong SNAPSHOT_NANOS = new AtomicLong();
    private static final AtomicLong SUBMITTED = new AtomicLong();
    private static final AtomicLong COMPLETIONS = new AtomicLong();
    private static final AtomicLong WORKER_NANOS = new AtomicLong();
    private static final AtomicLong SUCCESS = new AtomicLong();
    private static final AtomicLong UNREACHABLE = new AtomicLong();
    private static final AtomicLong BUDGET_EXHAUSTED = new AtomicLong();
    private static final AtomicLong STALE = new AtomicLong();
    private static final AtomicLong CANCELLED = new AtomicLong();
    private static final AtomicLong UNSUPPORTED = new AtomicLong();

    private LayeredPathMetrics() {
    }

    public record Snapshot(
            long requests,
            long cacheHits,
            long cacheStores,
            long snapshots,
            long snapshotNanos,
            long submitted,
            long completions,
            long workerNanos,
            long success,
            long unreachable,
            long budgetExhausted,
            long stale,
            long cancelled,
            long unsupported) {
    }

    public static Snapshot snapshot() {
        return new Snapshot(
                REQUESTS.get(),
                CACHE_HITS.get(),
                CACHE_STORES.get(),
                SNAPSHOTS.get(),
                SNAPSHOT_NANOS.get(),
                SUBMITTED.get(),
                COMPLETIONS.get(),
                WORKER_NANOS.get(),
                SUCCESS.get(),
                UNREACHABLE.get(),
                BUDGET_EXHAUSTED.get(),
                STALE.get(),
                CANCELLED.get(),
                UNSUPPORTED.get());
    }

    static void request() {
        REQUESTS.incrementAndGet();
    }

    static void cacheHit() {
        CACHE_HITS.incrementAndGet();
    }

    static void cacheStore() {
        CACHE_STORES.incrementAndGet();
    }

    static void snapshot(long nanos) {
        SNAPSHOTS.incrementAndGet();
        SNAPSHOT_NANOS.addAndGet(nanos);
    }

    static void submitted() {
        SUBMITTED.incrementAndGet();
    }

    static void completion(long workerNanos, PathService.Status status) {
        COMPLETIONS.incrementAndGet();
        WORKER_NANOS.addAndGet(workerNanos);
        switch (status) {
            case SUCCESS -> SUCCESS.incrementAndGet();
            case UNREACHABLE -> UNREACHABLE.incrementAndGet();
            case NODE_BUDGET_EXHAUSTED -> BUDGET_EXHAUSTED.incrementAndGet();
            case STALE -> STALE.incrementAndGet();
            case CANCELLED -> CANCELLED.incrementAndGet();
            case UNSUPPORTED -> UNSUPPORTED.incrementAndGet();
        }
    }

    static void stale() {
        STALE.incrementAndGet();
    }
}
