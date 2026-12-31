package io.github.ik4w4.lotus.pets;

import io.github.ik4w4.lotus.core.data.BoundedWriter;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Own SQLite file (plugins/LotusPets/pets.db). Owned/active pets
 * migrate one-way from LotusShop shop.db player_state
 * (pets, active_pet): only rows absent here are imported, so
 * restarts never overwrite Pets data with stale shop.db values.
 *
 * Persistence: all rows load into memory at enable and memory is
 * authoritative in-session; saves queue on one bounded async writer
 * ({@link BoundedWriter}, WAL, synchronous=NORMAL), coalesced per
 * player so a burst of call/dismiss saves costs one write. No
 * caller thread waits on disk or fsync; when the bounded queue is
 * full a save reports false and the in-memory state stands (the
 * next save, or the disable save-all + drain, retries it). Pet
 * purchases check {@link #canSaveState} before charging.
 */
public final class PetStore {
    public static final class State {
        public final Set<String> pets = Collections.newSetFromMap(
                new java.util.concurrent.ConcurrentHashMap<String, Boolean>());
        public volatile String activePet = "";
        /** Per-player toggles: -1 unset (config default), 0 off, 1 on. */
        public volatile int noiseOn = -1;
        public volatile int particlesOn = -1;
    }

    private final Connection conn;
    private final Logger logger;
    private final BoundedWriter writer;
    private final Map<UUID, State> states = new HashMap<UUID, State>();
    /** UUIDs with a player_pets row on disk or queued. */
    private final Set<UUID> knownRows = new HashSet<UUID>();
    private boolean closed = false;

    public PetStore(File file, Logger logger) throws Exception {
        this.logger = logger;
        Class.forName("org.sqlite.JDBC");
        conn = DriverManager.getConnection(
                "jdbc:sqlite:" + file.getAbsolutePath());
        Statement st = conn.createStatement();
        st.execute("PRAGMA journal_mode=WAL");
        st.execute("PRAGMA synchronous=NORMAL");
        st.execute("PRAGMA busy_timeout=5000");
        st.execute("CREATE TABLE IF NOT EXISTS player_pets("
                + "uuid TEXT PRIMARY KEY,pets TEXT,active_pet TEXT,"
                + "noise_on INTEGER DEFAULT -1,"
                + "particles_on INTEGER DEFAULT -1)");
        // Migration: older pets.db files lack the toggle columns.
        java.util.Set<String> columns = new HashSet<String>();
        ResultSet cols = st.executeQuery(
                "PRAGMA table_info(player_pets)");
        while (cols.next()) columns.add(cols.getString(2));
        cols.close();
        if (!columns.contains("noise_on")) {
            st.execute("ALTER TABLE player_pets ADD COLUMN "
                    + "noise_on INTEGER DEFAULT -1");
        }
        if (!columns.contains("particles_on")) {
            st.execute("ALTER TABLE player_pets ADD COLUMN "
                    + "particles_on INTEGER DEFAULT -1");
        }
        ResultSet rs = st.executeQuery(
                "SELECT uuid,pets,active_pet,noise_on,particles_on"
                + " FROM player_pets");
        while (rs.next()) {
            UUID uuid = parseUuid(rs.getString(1));
            if (uuid == null) continue;
            State state = new State();
            splitInto(rs.getString(2), state.pets);
            state.activePet = rs.getString(3) == null ? ""
                    : rs.getString(3).trim().toLowerCase(java.util.Locale.ROOT);
            state.noiseOn = rs.getInt(4);
            state.particlesOn = rs.getInt(5);
            states.put(uuid, state);
            knownRows.add(uuid);
        }
        rs.close();
        st.close();
        writer = new BoundedWriter("LotusPets-DB", logger);
    }

    private static UUID parseUuid(String raw) {
        if (raw == null) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void warn(String msg) {
        if (logger != null) logger.warning("LotusPets store: " + msg);
    }

    /** Pending writes right now (bounded; see BoundedWriter). */
    public int pendingWrites() {
        return writer.pendingCount();
    }

    /** Bounded queue capacity. */
    public int writerCapacity() {
        return writer.capacity();
    }

    /** True while a state save for this player would be accepted. */
    public synchronized boolean canSaveState(UUID uuid) {
        return !closed && writer.canAcceptCoalesced("pets:" + uuid);
    }

    /** Wait for queued writes to land (bounded). Disable/tests only. */
    public boolean flushWrites(long timeoutMs) {
        return writer.flush(timeoutMs);
    }

    public synchronized State state(UUID uuid) {
        State out = states.get(uuid);
        if (out == null) {
            out = new State();
            states.put(uuid, out);
        }
        return out;
    }

    public synchronized State peekState(UUID uuid) {
        return states.get(uuid);
    }

    /**
     * Queue a state save (coalesced per player, snapshot taken now).
     * Returns whether it was accepted; false = queue full/closing,
     * in-memory state stands and the next save retries it.
     */
    public synchronized boolean saveState(final UUID uuid) {
        State state = states.get(uuid);
        if (state == null) return true;
        knownRows.add(uuid);
        final String pets = join(state.pets);
        final String active = state.activePet == null ? "" : state.activePet;
        final int noiseOn = state.noiseOn;
        final int particlesOn = state.particlesOn;
        boolean accepted = writer.submitCoalesced("pets:" + uuid,
                new Runnable() {
                    @Override
                    public void run() {
                        try {
                            PreparedStatement p = conn.prepareStatement(
                                    "INSERT INTO player_pets"
                                    + "(uuid,pets,active_pet,noise_on,"
                                    + "particles_on) VALUES(?,?,?,?,?)"
                                    + " ON CONFLICT(uuid) DO UPDATE SET"
                                    + " pets=?,active_pet=?,noise_on=?,"
                                    + "particles_on=?");
                            p.setString(1, uuid.toString());
                            p.setString(2, pets);
                            p.setString(3, active);
                            p.setInt(4, noiseOn);
                            p.setInt(5, particlesOn);
                            p.setString(6, pets);
                            p.setString(7, active);
                            p.setInt(8, noiseOn);
                            p.setInt(9, particlesOn);
                            p.executeUpdate(); p.close();
                        } catch (Exception e) {
                            warn("save write failed: " + e);
                        }
                    }
                });
        if (!accepted) {
            warn("save not queued: write queue full or closing");
        }
        return accepted;
    }

    /** Name kept for callers; queued async, see {@link #saveState}. */
    public boolean saveStateSync(UUID uuid) {
        return saveState(uuid);
    }

    /**
     * Import owned/active from shop.db; returns rows imported.
     * Imported rows apply to memory at once and queue as one batch
     * write; rows already known here are never overwritten.
     */
    public synchronized int migrateFromShopDb(File shopDb) {
        if (shopDb == null || !shopDb.isFile()) return 0;
        final List<String[]> rows = new ArrayList<String[]>();
        Connection other = null;
        try {
            other = DriverManager.getConnection(
                    "jdbc:sqlite:" + shopDb.getAbsolutePath());
            Statement st = other.createStatement();
            ResultSet rs = st.executeQuery(
                    "SELECT uuid,pets,active_pet FROM player_state");
            while (rs.next()) {
                UUID uuid = parseUuid(rs.getString(1));
                if (uuid == null || knownRows.contains(uuid)) continue;
                String pets = rs.getString(2) == null ? "" : rs.getString(2);
                String active = rs.getString(3) == null ? ""
                        : rs.getString(3).trim().toLowerCase(java.util.Locale.ROOT);
                if (pets.trim().isEmpty() && active.trim().isEmpty()) {
                    continue;
                }
                State existing = states.get(uuid);
                if (existing != null && (!existing.pets.isEmpty()
                        || (existing.activePet != null
                                && !existing.activePet.isEmpty()))) {
                    continue; // unsaved in-memory state wins
                }
                State state = existing == null ? new State() : existing;
                splitInto(pets, state.pets);
                state.activePet = active;
                states.put(uuid, state);
                knownRows.add(uuid);
                rows.add(new String[]{uuid.toString(), pets, active});
            }
            rs.close(); st.close();
        } catch (Exception e) {
            warn("shop.db migration skipped: " + e);
        } finally {
            if (other != null) {
                try { other.close(); } catch (Exception ignored) { }
            }
        }
        if (!rows.isEmpty()) {
            boolean queued = writer.submit(new Runnable() {
                @Override
                public void run() {
                    try {
                        for (String[] row : rows) {
                            PreparedStatement p = conn.prepareStatement(
                                    "INSERT OR IGNORE INTO player_pets"
                                    + "(uuid,pets,active_pet) VALUES(?,?,?)");
                            p.setString(1, row[0]);
                            p.setString(2, row[1]);
                            p.setString(3, row[2]);
                            p.executeUpdate(); p.close();
                        }
                    } catch (Exception e) {
                        warn("shop.db migration write failed: " + e);
                    }
                }
            });
            if (!queued) {
                warn("shop.db migration write not queued: queue full");
            }
            if (logger != null) {
                logger.info("LotusPets migrated " + rows.size()
                        + " player row(s) from LotusShop shop.db"
                        + " (owned/active pets kept).");
            }
        }
        return rows.size();
    }

    static void splitInto(String text, Set<String> out) {
        if (text == null) return;
        for (String part : text.split(",")) {
            String id = part.trim().toLowerCase(java.util.Locale.ROOT);
            if (!id.isEmpty()) out.add(id);
        }
    }

    static String join(Set<String> set) {
        List<String> list = new ArrayList<String>(set);
        Collections.sort(list);
        StringBuilder sb = new StringBuilder();
        for (String s : list) {
            if (sb.length() > 0) sb.append(',');
            sb.append(s);
        }
        return sb.toString();
    }

    /** Final snapshots for every cached player, drain, close. */
    public synchronized void close() {
        if (closed) return;
        closed = true;
        List<UUID> rejected = new ArrayList<UUID>();
        for (UUID uuid : new ArrayList<UUID>(states.keySet())) {
            if (!saveState(uuid)) rejected.add(uuid);
        }
        if (!rejected.isEmpty()) {
            // More cached players than pending slots: drain, retry.
            writer.flush(10000L);
            for (UUID uuid : rejected) saveState(uuid);
        }
        writer.close(10000L);
        try { conn.close(); } catch (Exception ignored) { }
    }
}
