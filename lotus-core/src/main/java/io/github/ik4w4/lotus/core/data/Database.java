package io.github.ik4w4.lotus.core.data;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite storage. The JDBC driver is the one Paper/Spigot already ship
 * (org.sqlite.JDBC, verified inside Paper 1.16.5 patched jar and in
 * Paper 26.3 libraries), so LotusCore shades nothing and downloads nothing.
 * If the driver is missing the plugin fails enable with a clear message
 * instead of silently falling back to a second storage format.
 *
 * Reads: all players loaded into cache at enable (small co-op SMP scale).
 * Writes: one bounded async writer ({@link BoundedWriter}, WAL,
 * synchronous=NORMAL). Player saves coalesce per player (latest
 * snapshot wins); ledger rows are ordered appends. No caller thread
 * waits on disk for a save: when the bounded queue is full the
 * economy fails closed (CoinMath.Result.STORAGE_FULL) before any
 * balance moves, instead of stalling the main thread or queueing
 * without bound. The queue drains on disable.
 */
public final class Database {

    private final Logger logger;
    private final File file;
    private Connection connection;
    private BoundedWriter writer;
    /**
     * Gamble-debit witness index ("uuid|reason") for journal
     * recovery: debits logged this session plus the most recent
     * persisted ones loaded at open, so the common recovery check
     * never waits on disk. A miss falls back to a queued DB query.
     */
    private final Set<String> gambleDebits = Collections.newSetFromMap(
            new ConcurrentHashMap<String, Boolean>());
    private final AtomicBoolean dropWarned = new AtomicBoolean(false);

    public Database(Logger logger, File dataFolder, String fileName) {
        this.logger = logger;
        this.file = new File(dataFolder, fileName);
    }

    public File getFile() {
        return file;
    }

    /** Opens the DB and creates tables. Returns false when unusable. */
    public boolean open() {
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            logger.severe("SQLite JDBC driver (org.sqlite.JDBC) not found. "
                    + "LotusCore needs a Paper/Spigot server, which ships it. Disabling.");
            return false;
        }
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
            try (Statement st = connection.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL");
                st.execute("PRAGMA synchronous=NORMAL");
                st.execute("PRAGMA busy_timeout=5000");
                st.execute("CREATE TABLE IF NOT EXISTS players ("
                        + "uuid TEXT PRIMARY KEY, "
                        + "name TEXT NOT NULL, "
                        + "coins INTEGER NOT NULL DEFAULT 0, "
                        + "level_xp INTEGER NOT NULL DEFAULT 0, "
                        + "claimed_level INTEGER NOT NULL DEFAULT 0, "
                        + "first_join INTEGER NOT NULL, "
                        + "last_join INTEGER NOT NULL)");
                // Migration for pre-claimed_level databases: add the
                // column (existing rows get 0 = current level claimed,
                // resolved by LevelService, never a retroactive payout).
                boolean hasClaimed = false;
                try (ResultSet cols = st.executeQuery(
                        "PRAGMA table_info(players)")) {
                    while (cols.next()) {
                        if ("claimed_level".equals(cols.getString(2))) {
                            hasClaimed = true;
                        }
                    }
                }
                if (!hasClaimed) {
                    st.execute("ALTER TABLE players ADD COLUMN "
                            + "claimed_level INTEGER NOT NULL DEFAULT 0");
                }
                st.execute("CREATE TABLE IF NOT EXISTS transactions ("
                        + "id INTEGER PRIMARY KEY AUTOINCREMENT, "
                        + "uuid TEXT NOT NULL, "
                        + "delta INTEGER NOT NULL, "
                        + "balance_after INTEGER NOT NULL, "
                        + "reason TEXT NOT NULL, "
                        + "created_at INTEGER NOT NULL)");
                st.execute("CREATE INDEX IF NOT EXISTS idx_tx_uuid ON transactions(uuid)");
                st.execute("CREATE INDEX IF NOT EXISTS idx_players_name ON players(name)");
            }
        } catch (SQLException e) {
            logger.log(Level.SEVERE, "Could not open LotusCore database " + file, e);
            return false;
        }
        loadRecentGambleDebits();
        writer = new BoundedWriter("LotusCore-DB", logger);
        return true;
    }

    /** Synchronous load of every known player. Called once at enable. */
    public List<PlayerData> loadAllPlayers() {
        List<PlayerData> players = new ArrayList<PlayerData>();
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT uuid, name, coins, level_xp, first_join, last_join, claimed_level FROM players")) {
            while (rs.next()) {
                UUID uuid;
                try {
                    uuid = UUID.fromString(rs.getString(1));
                } catch (IllegalArgumentException | NullPointerException e) {
                    logger.warning("Skipping player row with bad UUID: "
                            + rs.getString(1));
                    continue;
                }
                String name = rs.getString(2);
                players.add(new PlayerData(
                        uuid,
                        name == null ? "" : name,
                        rs.getLong(3),
                        rs.getLong(4),
                        rs.getLong(5),
                        rs.getLong(6),
                        rs.getInt(7)));
            }
        } catch (SQLException e) {
            logger.log(Level.SEVERE, "Could not load players from database", e);
        }
        return players;
    }

    /**
     * Queue an upsert of the player's current state (snapshot taken
     * now, coalesced per player). Never waits on disk. False when
     * the bounded queue is full/closing: the in-memory state stands
     * and the next save (or the disable save-all) retries it.
     */
    public boolean savePlayerAsync(final PlayerData data) {
        return savePlayerAsync(data, null);
    }

    /** As {@link #savePlayerAsync(PlayerData)}, against a reservation. */
    public boolean savePlayerAsync(final PlayerData data,
                                   BoundedWriter.Reservation reservation) {
        BoundedWriter w = writer;
        if (w == null) {
            warnDropped();
            return false;
        }
        boolean accepted = w.submitCoalescedReserved(reservation,
                "player:" + data.getUuid(), saveTask(data));
        if (!accepted) warnDropped();
        return accepted;
    }

    /**
     * Name kept for callers; no longer synchronous. Queues the save
     * on the bounded writer and returns whether it was accepted -
     * the caller never waits for the disk. Durability comes from
     * queue order (ledger row first, then the balance snapshot) and
     * the disable drain, not from blocking the main thread.
     */
    public boolean savePlayerSync(final PlayerData data) {
        return savePlayerAsync(data);
    }

    /** True while {@code extra} more writes would be accepted. */
    public boolean canAcceptWrites(int extra) {
        BoundedWriter w = writer;
        return w != null && w.canAccept(extra);
    }

    /**
     * Hold capacity for one economy operation's writes (ledger +
     * snapshot), or null when full/closing. The caller refuses
     * before moving any balance; reserved writes are then never
     * refused mid-operation. Release when the operation ends.
     */
    public BoundedWriter.Reservation reserveWrites(int slots) {
        BoundedWriter w = writer;
        return w == null ? null : w.tryReserve(slots);
    }

    /** Return a reservation's unused slots. Null-safe. */
    public void releaseWrites(BoundedWriter.Reservation reservation) {
        BoundedWriter w = writer;
        if (w != null) w.release(reservation);
    }

    /** Pending writes right now (ordered + coalesced). */
    public int pendingWrites() {
        BoundedWriter w = writer;
        return w == null ? 0 : w.pendingCount();
    }

    /** Bounded queue capacity (pending writes before backpressure). */
    public int writerCapacity() {
        BoundedWriter w = writer;
        return w == null ? 0 : w.capacity();
    }

    /**
     * Wait until every queued write has landed (bounded). Disable /
     * tests only - never a hot path.
     */
    public boolean flushSync() {
        BoundedWriter w = writer;
        return w == null || w.flush(10000L);
    }

    /**
     * True when the ledger holds a row for this uuid+reason with a
     * negative delta (a recorded charge). Used by gambling
     * recovery: a PREPARED bet is refunded only when its deduction
     * actually reached the ledger, never on speculation (that would
     * mint the bet after a crash that hit before deduction).
     *
     * Fast path: the in-memory gamble-debit index (this session's
     * debits + the most recent persisted ones loaded at open)
     * answers without touching disk. Only a miss - an old bet from
     * before the loaded window - queues a query behind pending
     * writes and waits (bounded 10s); that is a once-per-recovery
     * path, not a save path. The ledger row is always queued before
     * the balance snapshot that carries the deduction, so a debit
     * missing from disk also means the persisted balance was never
     * deducted: voiding is exact either way.
     */
    public boolean hasLedgerDebit(UUID uuid, String reason) {
        return hasLedgerDebit(uuid, reason, true);
    }

    private boolean hasLedgerDebit(final UUID uuid, final String reason,
                                   boolean retryAfterDrain) {
        String key = uuid + "|" + (reason == null ? "" : reason);
        if (gambleDebits.contains(key)) return true;
        BoundedWriter w = writer;
        if (w == null || w.isShutdown()) return false;
        final AtomicBoolean found = new AtomicBoolean(false);
        final CountDownLatch done = new CountDownLatch(1);
        boolean queued = w.submit(new Runnable() {
            @Override
            public void run() {
                try (PreparedStatement ps = connection.prepareStatement(
                        "SELECT 1 FROM transactions WHERE uuid=?"
                        + " AND reason=? AND delta<0 LIMIT 1")) {
                    ps.setString(1, uuid.toString());
                    ps.setString(2, reason == null ? "" : reason);
                    try (ResultSet rs = ps.executeQuery()) {
                        found.set(rs.next());
                    }
                } catch (SQLException e) {
                    logger.log(Level.WARNING,
                            "LotusCore ledger lookup failed for " + uuid, e);
                } finally {
                    done.countDown();
                }
            }
        });
        if (!queued) {
            if (!retryAfterDrain) {
                logger.warning("LotusCore ledger lookup refused: write "
                        + "queue full; treating debit as unproven for "
                        + uuid + " (" + reason + ").");
                return false;
            }
            // Queue full of held/pending writes: drain (bounded,
            // recovery-only path) and retry once before giving up.
            w.flush(10000L);
            return hasLedgerDebit(uuid, reason, false);
        }
        try {
            if (!done.await(10L, TimeUnit.SECONDS)) {
                logger.warning("LotusCore ledger lookup timed out for "
                        + uuid + " (" + reason + ").");
                return false;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
        if (found.get()) gambleDebits.add(key);
        return found.get();
    }

    /** Load the recent gamble-debit witness index. Enable-time only. */
    private void loadRecentGambleDebits() {
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT uuid, reason FROM transactions"
                     + " WHERE delta<0 AND reason LIKE 'gamble-%'"
                     + " ORDER BY id DESC LIMIT 10000")) {
            while (rs.next()) {
                gambleDebits.add(rs.getString(1) + "|" + rs.getString(2));
            }
        } catch (SQLException e) {
            logger.log(Level.WARNING,
                    "Could not load gamble debit index; recovery "
                    + "lookups will query the ledger directly", e);
        }
    }

    private Runnable saveTask(final PlayerData data) {
        // Snapshot under the data lock: reading fields one by one could
        // persist coins from after a change with XP from before it.
        final String uuid;
        final String name;
        final long coins;
        final long levelXp;
        final long firstJoin;
        final long lastJoin;
        final int claimedLevel;
        synchronized (data) {
            uuid = data.getUuid().toString();
            name = data.getName() == null ? "" : data.getName();
            coins = data.getCoins();
            levelXp = data.getLevelXp();
            firstJoin = data.getFirstJoin();
            lastJoin = data.getLastJoin();
            claimedLevel = data.getClaimedLevel();
        }
        return new Runnable() {
            @Override
            public void run() {
                try (PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO players (uuid, name, coins, level_xp, first_join, last_join, claimed_level) "
                                + "VALUES (?, ?, ?, ?, ?, ?, ?) "
                                + "ON CONFLICT(uuid) DO UPDATE SET name=excluded.name, "
                                + "coins=excluded.coins, level_xp=excluded.level_xp, "
                                + "claimed_level=excluded.claimed_level, "
                                + "last_join=excluded.last_join")) {
                    ps.setString(1, uuid);
                    ps.setString(2, name);
                    ps.setLong(3, coins);
                    ps.setLong(4, levelXp);
                    ps.setLong(5, firstJoin);
                    ps.setLong(6, lastJoin);
                    ps.setInt(7, claimedLevel);
                    ps.executeUpdate();
                } catch (SQLException e) {
                    logger.log(Level.SEVERE, "Could not save player " + uuid, e);
                }
            }
        };
    }

    /**
     * Queue one ledger row (ordered append, never coalesced).
     * False when the bounded queue is full/closing; the economy
     * pre-checks capacity before moving any balance, so a refusal
     * here means a race filled the queue in between - logged
     * SEVERE, the balance snapshot still lands via its own save.
     */
    public boolean logTransactionAsync(final UUID uuid, final long delta,
                                    final long balanceAfter,
                                    final String reason) {
        return logTransactionAsync(uuid, delta, balanceAfter, reason, null);
    }

    /** As above, against a reservation held for this operation. */
    public boolean logTransactionAsync(final UUID uuid, final long delta,
                                    final long balanceAfter,
                                    final String reason,
                                    BoundedWriter.Reservation reservation) {
        if (delta < 0L && reason != null && reason.startsWith("gamble-")) {
            if (gambleDebits.size() > 20000) gambleDebits.clear();
            gambleDebits.add(uuid + "|" + reason);
        }
        final long now = System.currentTimeMillis();
        BoundedWriter w = writer;
        boolean accepted = w != null && w.submitReserved(reservation,
                new Runnable() {
            @Override
            public void run() {
                try (PreparedStatement ps = connection.prepareStatement(
                        "INSERT INTO transactions (uuid, delta, balance_after, reason, created_at) "
                                + "VALUES (?, ?, ?, ?, ?)")) {
                    ps.setString(1, uuid.toString());
                    ps.setLong(2, delta);
                    ps.setLong(3, balanceAfter);
                    ps.setString(4, reason == null ? "" : reason);
                    ps.setLong(5, now);
                    ps.executeUpdate();
                } catch (SQLException e) {
                    logger.log(Level.SEVERE, "Could not write transaction ledger", e);
                }
            }
        });
        if (!accepted) {
            logger.severe("LotusCore ledger row dropped (write queue "
                    + "full or closing): " + uuid + " delta " + delta
                    + " reason " + reason
                    + ". Balance state is unaffected.");
        }
        return accepted;
    }

    private void warnDropped() {
        if (dropWarned.compareAndSet(false, true)) {
            logger.warning("LotusCore database save not queued: writer "
                    + "is full or shut down (disk far behind, or plugin "
                    + "disabling). In-memory state stands; further "
                    + "drops are silent.");
        }
    }

    /** Drain queued writes (bounded) and close. Called at disable. */
    public void close() {
        if (writer != null) {
            writer.close(10000L);
            writer = null;
        }
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException e) {
                logger.log(Level.WARNING, "Error closing LotusCore database", e);
            }
            connection = null;
        }
    }
}
