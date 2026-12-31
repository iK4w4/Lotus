package io.github.ik4w4.lotus.core.data;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * One daemon writer thread with a hard-bounded pending queue, shared
 * by the Lotus stores (Core, Shop, Skills, Chance, Pets) so no
 * caller thread -
 * above all the server main thread - ever waits on disk for a save.
 *
 * Two submission kinds:
 * <ul>
 *   <li>{@link #submit(Runnable)}: ordered, append-only work (ledger
 *       rows, journal transitions). Runs in submission order.</li>
 *   <li>{@link #submitCoalesced(String, Runnable)}: latest-snapshot
 *       state saves. A second save for the same key while the first
 *       is still pending replaces it instead of queueing another
 *       write, so a burst of saves for one player costs one write.
 *       The replacement takes the newest sequence number, so it can
 *       never jump ahead of ordered work submitted before it (a
 *       balance snapshot must not land before its ledger row).</li>
 * </ul>
 *
 * The bound counts ordered + coalesced pending entries together.
 * Submission never blocks and never runs the task on the caller
 * thread: when the queue is full (or the writer is closing) it
 * returns false and the caller decides - money paths fail closed
 * before anything is deducted, state saves stay in memory and are
 * retried by the next save / the disable flush. A full queue means
 * the disk is already ~{@link #DEFAULT_CAPACITY} writes behind;
 * refusing new work beats an unbounded queue eating memory or the
 * main thread stalling on fsync.
 *
 * Multi-write money operations (ledger + snapshot, journal
 * prepare/fund/settle) first {@link #tryReserve(int) reserve} their
 * slots: reserved capacity is held against other submissions, so a
 * later write in the sequence can never be refused after an
 * earlier step already moved money. Unused reservation is released
 * when the operation ends.
 *
 * Java 8, no Bukkit types: unit-tested directly.
 */
public final class BoundedWriter {

    /** Pending entries (ordered + coalesced) before backpressure. */
    public static final int DEFAULT_CAPACITY = 1024;

    private static final class Entry {
        long seq;
        String key; // null = ordered
        Runnable task;
    }

    private final String name;
    private final int capacity;
    private final Logger logger;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition changed = lock.newCondition();
    private final ArrayDeque<Entry> queue = new ArrayDeque<Entry>();
    private final Map<String, Entry> coalesced =
            new HashMap<String, Entry>();
    private long nextSeq = 0L;
    private int reserved = 0;
    private boolean shutdown = false;
    private boolean terminated = false;
    private boolean running = false;
    private final Thread thread;

    public BoundedWriter(String name, Logger logger) {
        this(name, DEFAULT_CAPACITY, logger);
    }

    public BoundedWriter(String name, int capacity, Logger logger) {
        this.name = name == null ? "Lotus-Writer" : name;
        this.capacity = Math.max(1, capacity);
        this.logger = logger;
        this.thread = new Thread(new Runnable() {
            @Override
            public void run() {
                loop();
            }
        }, this.name);
        this.thread.setDaemon(true);
        this.thread.start();
    }

    public int capacity() {
        return capacity;
    }

    /** Pending entries right now (ordered + coalesced, excl. running). */
    public int pendingCount() {
        lock.lock();
        try {
            return queue.size() + coalesced.size();
        } finally {
            lock.unlock();
        }
    }

    /** True while {@code extra} more entries would be accepted. */
    public boolean canAccept(int extra) {
        lock.lock();
        try {
            return !shutdown
                    && queue.size() + coalesced.size() + reserved
                            + Math.max(0, extra) <= capacity;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Queue ordered work. False when full/closing; the task is then
     * NOT run anywhere - the caller must handle the refusal.
     */
    public boolean submit(Runnable task) {
        if (task == null) return false;
        lock.lock();
        try {
            if (shutdown || queue.size() + coalesced.size() + reserved
                    >= capacity) {
                return false;
            }
            Entry entry = new Entry();
            entry.seq = nextSeq++;
            entry.task = task;
            queue.addLast(entry);
            changed.signal();
            return true;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Queue a latest-snapshot save under {@code key}, replacing any
     * still-pending save for the same key. False only when a NEW key
     * would pass the bound, or the writer is closing.
     */
    public boolean submitCoalesced(String key, Runnable task) {
        if (key == null || task == null) return false;
        lock.lock();
        try {
            if (shutdown) return false;
            Entry existing = coalesced.get(key);
            if (existing != null) {
                existing.task = task;
                existing.seq = nextSeq++;
                changed.signal();
                return true;
            }
            if (queue.size() + coalesced.size() + reserved >= capacity) {
                return false;
            }
            Entry entry = new Entry();
            entry.seq = nextSeq++;
            entry.key = key;
            entry.task = task;
            coalesced.put(key, entry);
            changed.signal();
            return true;
        } finally {
            lock.unlock();
        }
    }

    /** True when a coalesced save for {@code key} would be accepted. */
    public boolean canAcceptCoalesced(String key) {
        lock.lock();
        try {
            return !shutdown && (coalesced.containsKey(key)
                    || queue.size() + coalesced.size() + reserved
                            < capacity);
        } finally {
            lock.unlock();
        }
    }

    /**
     * Held capacity for one multi-write operation. Consume with
     * {@link #submitReserved} / {@link #submitCoalescedReserved};
     * {@link #release(Reservation)} returns whatever is unused.
     * Not thread-safe: one operation owns its reservation.
     */
    public static final class Reservation {
        private int remaining;
        private Reservation(int slots) { this.remaining = slots; }
        public int remaining() { return remaining; }
    }

    /**
     * Hold {@code slots} of capacity for upcoming writes, or null
     * when they do not fit (caller fails closed before moving
     * money). Held slots count against every other submission.
     */
    public Reservation tryReserve(int slots) {
        if (slots <= 0) return new Reservation(0);
        lock.lock();
        try {
            if (shutdown || queue.size() + coalesced.size() + reserved
                    + slots > capacity) {
                return null;
            }
            reserved += slots;
            return new Reservation(slots);
        } finally {
            lock.unlock();
        }
    }

    /** Return a reservation's unused slots. Null-safe, idempotent. */
    public void release(Reservation reservation) {
        if (reservation == null || reservation.remaining <= 0) return;
        lock.lock();
        try {
            reserved -= reservation.remaining;
            reservation.remaining = 0;
            changed.signalAll();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Queue ordered work against a reservation: always accepted
     * while the reservation has slots and the writer thread is
     * alive (even while closing/draining), because the capacity
     * was held for exactly this write. Falls back to a normal
     * submission when the reservation is exhausted/null.
     */
    public boolean submitReserved(Reservation reservation, Runnable task) {
        if (task == null) return false;
        lock.lock();
        try {
            if (reservation == null || reservation.remaining <= 0) {
                // fall through to normal bound check below
            } else if (!terminated) {
                reservation.remaining--;
                reserved--;
                Entry entry = new Entry();
                entry.seq = nextSeq++;
                entry.task = task;
                queue.addLast(entry);
                changed.signal();
                return true;
            } else {
                return false;
            }
            if (shutdown || queue.size() + coalesced.size() + reserved
                    >= capacity) {
                return false;
            }
            Entry entry = new Entry();
            entry.seq = nextSeq++;
            entry.task = task;
            queue.addLast(entry);
            changed.signal();
            return true;
        } finally {
            lock.unlock();
        }
    }

    /** Coalesced save against a reservation; see submitReserved. */
    public boolean submitCoalescedReserved(Reservation reservation,
                                           String key, Runnable task) {
        if (key == null || task == null) return false;
        lock.lock();
        try {
            Entry existing = coalesced.get(key);
            if (existing != null) {
                if (reservation != null && reservation.remaining > 0
                        && !terminated) {
                    reservation.remaining--;
                    reserved--;
                }
                existing.task = task;
                existing.seq = nextSeq++;
                changed.signal();
                return true;
            }
            if (reservation != null && reservation.remaining > 0) {
                if (terminated) return false;
                reservation.remaining--;
                reserved--;
            } else if (shutdown || queue.size() + coalesced.size()
                    + reserved >= capacity) {
                return false;
            }
            Entry entry = new Entry();
            entry.seq = nextSeq++;
            entry.key = key;
            entry.task = task;
            coalesced.put(key, entry);
            changed.signal();
            return true;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Wait until every pending entry has run (bounded). Disable and
     * tests only - never a hot path: the caller waits on the disk
     * here by design.
     */
    public boolean flush(long timeoutMs) {
        long deadline = System.nanoTime()
                + TimeUnit.MILLISECONDS.toNanos(Math.max(0L, timeoutMs));
        lock.lock();
        try {
            while (running || !queue.isEmpty() || !coalesced.isEmpty()) {
                long left = deadline - System.nanoTime();
                if (left <= 0L) return false;
                try {
                    changed.awaitNanos(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                }
            }
            return true;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Stop accepting work, drain everything pending, then stop the
     * thread. Bounded: after {@code timeoutMs} the thread is
     * interrupted and given 2s more. True when fully drained.
     */
    public boolean close(long timeoutMs) {
        lock.lock();
        try {
            shutdown = true;
            changed.signalAll();
        } finally {
            lock.unlock();
        }
        boolean drained = flush(timeoutMs);
        try {
            thread.join(Math.max(1L, Math.min(timeoutMs, 2000L)));
            if (thread.isAlive()) {
                if (logger != null) {
                    logger.warning(name + " did not drain in "
                            + timeoutMs + "ms; interrupting it. "
                            + pendingCount() + " write(s) may be lost.");
                }
                thread.interrupt();
                thread.join(2000L);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return drained && !thread.isAlive();
    }

    public boolean isShutdown() {
        lock.lock();
        try {
            return shutdown;
        } finally {
            lock.unlock();
        }
    }

    private void loop() {
        while (true) {
            Entry next;
            lock.lock();
            try {
                while (queue.isEmpty() && coalesced.isEmpty()) {
                    if (shutdown) {
                        terminated = true;
                        changed.signalAll();
                        return;
                    }
                    try {
                        changed.await();
                    } catch (InterruptedException e) {
                        if (shutdown && queue.isEmpty()
                                && coalesced.isEmpty()) {
                            terminated = true;
                            changed.signalAll();
                            return;
                        }
                    }
                }
                next = takeOldestLocked();
                running = true;
            } finally {
                lock.unlock();
            }
            try {
                next.task.run();
            } catch (Throwable t) {
                // One bad write must never kill the writer: every
                // later save would silently stop landing.
                if (logger != null) {
                    logger.log(Level.SEVERE,
                            name + " write failed", t);
                }
            }
            lock.lock();
            try {
                running = false;
                changed.signalAll();
            } finally {
                lock.unlock();
            }
        }
    }

    /** Caller holds the lock; at least one entry is pending. */
    private Entry takeOldestLocked() {
        Entry head = queue.peekFirst();
        Entry oldestCoalesced = null;
        for (Entry entry : coalesced.values()) {
            if (oldestCoalesced == null || entry.seq < oldestCoalesced.seq) {
                oldestCoalesced = entry;
            }
        }
        if (oldestCoalesced != null
                && (head == null || oldestCoalesced.seq < head.seq)) {
            coalesced.remove(oldestCoalesced.key);
            return oldestCoalesced;
        }
        return queue.pollFirst();
    }
}
