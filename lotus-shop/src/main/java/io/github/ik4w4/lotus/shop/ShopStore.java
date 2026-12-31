package io.github.ik4w4.lotus.shop;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import io.github.ik4w4.lotus.core.data.BoundedWriter;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * Own SQLite file (plugins/LotusShop/shop.db): server-bundled JDBC driver,
 * WAL, in-memory cache, single async writer, flush on disable. Separate
 * from Core/Skills so Shop can be removed without touching their data.
 * Tables: player_state, backpack_items.
 *
 * The writer queue is hard-bounded ({@link BoundedWriter}, 1024
 * pending, same as Core/Chance/Pets): submission never blocks and
 * never runs a write on the caller thread. State/backpack saves and
 * placed-block records coalesce per player/block - a burst costs one
 * latest-snapshot write. When the queue is full (disk ~1024 writes
 * behind) an async save is refused, the in-memory state stands, the
 * key is marked dirty, and the next save / flush / disable retries
 * the latest snapshot; nothing queues without bound and the main
 * thread never stalls on disk.
 *
 * Money-critical transitions (purchases) use the
 * *Sync saves: the write joins the same single-writer queue (so ordering
 * is preserved) and the caller waits for it (bounded, 10s), closing
 * the crash window where coins/items moved but the state row did
 * not. A full/closing queue refuses a sync save at once with false -
 * it is never run inline - so callers that check the result fail
 * closed before money moves.
 */
public final class ShopStore {
    public static final class State {
        // Concurrent maps/sets: placeholder reads may run off-thread.
        /** Owned perk tiers by id, 1..5. Absent = not owned. */
        public final Map<String, Integer> perkTiers =
                new ConcurrentHashMap<String, Integer>();
        /** Owned perks the player toggled off (absent = on). */
        public final Set<String> perksOff =
                java.util.Collections.newSetFromMap(
                        new ConcurrentHashMap<String, Boolean>());
        public int backpackSlots = 9;
        /** Last Second Wind save, epoch ms; 0 = never used. */
        public long secondWindLast = 0L;
        /**
         * Sell-box journal: base64 stacks joined by ';', "" = empty.
         * Written while the sell GUI is open, cleared inside the
         * confirm/return transition before any payment, restored to
         * the player on join after a crash/restart. Never paid from.
         */
        public String sellJournal = "";

        public int perkTier(String id) {
            Integer t = id == null ? null : perkTiers.get(id);
            return t == null ? 0 : PerkMath.clampTier(t.intValue());
        }
        /** Owned and toggled on (admin/world gates checked elsewhere). */
        public boolean perkOn(String id) {
            return perkTier(id) > 0 && !perksOff.contains(id);
        }
    }

    private final Connection conn;
    private final BoundedWriter writer;
    /** Coalesced keys refused by a full queue; retried on flush. */
    private final Set<String> dirty =
            ConcurrentHashMap.newKeySet();
    private final Logger logger;
    private volatile boolean closed = false;
    private final Map<UUID, State> states = new ConcurrentHashMap<UUID, State>();
    private final Map<UUID, Map<Integer, String>> backpack =
            new ConcurrentHashMap<UUID, Map<Integer, String>>();
    /**
     * Placed shop-bought blocks: "world|x|y|z" -> material name.
     * Drops of these blocks are re-tagged shop_bought (Round 2
     * place/mine laundering). Cache is authoritative in-session;
     * writes are async on the same single writer, so a crash in
     * the seconds after placing can lose a record (the block then
     * drops untagged) - bounded, documented, never a dupe.
     */
    private final Map<String, String> placedTagged =
            new ConcurrentHashMap<String, String>();

    public ShopStore(File file) throws Exception { this(file, null); }

    public ShopStore(File file, Logger logger) throws Exception {
        this.logger = logger;
        Class.forName("org.sqlite.JDBC");
        conn = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        Statement st = conn.createStatement();
        st.execute("PRAGMA journal_mode=WAL");
        st.execute("PRAGMA synchronous=NORMAL");
        st.execute("PRAGMA busy_timeout=5000");
        st.execute("CREATE TABLE IF NOT EXISTS player_state(uuid TEXT PRIMARY KEY,"
                + "perks TEXT,pets TEXT,active_pet TEXT,backpack_slots INTEGER,"
                + "crate_pending TEXT)");
        // Tiered-perks + sell-journal columns, added to older DBs in
        // place. Legacy rows have NULL perk_tiers and migrate from the
        // perks CSV (owned = tier I) on load below.
        ensureColumn(st, "player_state", "perk_tiers", "TEXT");
        ensureColumn(st, "player_state", "perks_off", "TEXT");
        ensureColumn(st, "player_state", "second_wind_last", "INTEGER");
        ensureColumn(st, "player_state", "sell_journal", "TEXT");
        st.execute("CREATE TABLE IF NOT EXISTS backpack_items(uuid TEXT,slot INTEGER,"
                + "data TEXT,PRIMARY KEY(uuid,slot))");
        st.execute("CREATE TABLE IF NOT EXISTS placed_tagged(world TEXT,"
                + "x INTEGER,y INTEGER,z INTEGER,material TEXT,"
                + "PRIMARY KEY(world,x,y,z))");
        ResultSet rs = st.executeQuery("SELECT uuid,perks,backpack_slots,perk_tiers,perks_off,second_wind_last,sell_journal FROM player_state");
        while (rs.next()) {
            try {
                State s = new State();
                String tiers = rs.getString(4);
                if (tiers != null && !tiers.trim().isEmpty()) {
                    s.perkTiers.putAll(PerkMath.parseTiers(tiers));
                } else {
                    // Legacy row: owned perks become tier I, no loss,
                    // no re-charge. Persisted in tier form on next save.
                    s.perkTiers.putAll(PerkMath.migrateLegacy(
                            PerkMath.parseIds(rs.getString(2))));
                }
                // Magnet+ removed (skill Magnet is sole owner):
                // owned tiers become Shop Discount, same prices.
                Integer magnetTier = s.perkTiers.remove("magnet_plus");
                if (magnetTier != null
                        && !s.perkTiers.containsKey("shop_discount")) {
                    s.perkTiers.put("shop_discount", magnetTier);
                }
                s.perksOff.addAll(PerkMath.parseIds(rs.getString(5)));
                if (s.perksOff.remove("magnet_plus")) {
                    s.perksOff.add("shop_discount");
                }
                s.backpackSlots = ShopValidate.snapBackpackSlots(rs.getInt(3));
                s.secondWindLast = Math.max(0L, rs.getLong(6));
                s.sellJournal = rs.getString(7) == null ? "" : rs.getString(7);
                states.put(UUID.fromString(rs.getString(1)), s);
            } catch (Exception e) {
                warn("skipping bad player_state row: " + e);
            }
        }
        rs = st.executeQuery("SELECT uuid,slot,data FROM backpack_items");
        while (rs.next()) {
            try {
                UUID u = UUID.fromString(rs.getString(1));
                int slot = rs.getInt(2);
                String data = rs.getString(3);
                if (slot < 0 || slot >= 54 || data == null || data.isEmpty()) {
                    warn("skipping bad backpack_items row slot=" + slot);
                    continue;
                }
                Map<Integer, String> m = backpack.get(u);
                if (m == null) {
                    m = new ConcurrentHashMap<Integer, String>();
                    backpack.put(u, m);
                }
                m.put(Integer.valueOf(slot), data);
            } catch (Exception e) {
                warn("skipping bad backpack_items row: " + e);
            }
        }
        rs = st.executeQuery(
                "SELECT world,x,y,z,material FROM placed_tagged");
        while (rs.next()) {
            placedTagged.put(placedKey(rs.getString(1), rs.getInt(2),
                    rs.getInt(3), rs.getInt(4)), rs.getString(5));
        }
        st.close();
        writer = new BoundedWriter("LotusShop-DB", logger);
    }

    /** ALTER TABLE ADD COLUMN when missing (older shop.db files). */
    private static void ensureColumn(Statement st, String table,
                                     String column, String type)
            throws Exception {
        ResultSet rs = st.executeQuery("PRAGMA table_info(" + table + ")");
        boolean found = false;
        while (rs.next()) {
            if (column.equals(rs.getString(2))) found = true;
        }
        rs.close();
        if (!found) {
            st.execute("ALTER TABLE " + table + " ADD COLUMN "
                    + column + " " + type);
        }
    }

    private void warn(String msg) {
        if (logger != null) logger.warning("LotusShop store: " + msg);
    }

    private static void splitInto(String csv, Set<String> out) {
        if (csv == null || csv.isEmpty()) return;
        for (String part : csv.split(",")) {
            String p = part.trim().toLowerCase();
            if (!p.isEmpty()) out.add(p);
        }
    }

    private static String join(Set<String> set) {
        StringBuilder sb = new StringBuilder();
        for (String s : set) { if (sb.length() > 0) sb.append(','); sb.append(s); }
        return sb.toString();
    }

    public State state(UUID u) {
        State s = states.get(u);
        if (s == null) {
            s = new State();
            State prev = states.putIfAbsent(u, s);
            if (prev != null) s = prev;
        }
        return s;
    }

    /** Existing state without creating one (placeholder reads). */
    public State peekState(UUID u) { return states.get(u); }

    public Map<Integer, String> backpackItems(UUID u) {
        Map<Integer, String> m = backpack.get(u);
        if (m == null) {
            m = new ConcurrentHashMap<Integer, String>();
            Map<Integer, String> prev = backpack.putIfAbsent(u, m);
            if (prev != null) m = prev;
        }
        return m;
    }

    // ---------- placed shop-bought blocks ----------
    private static String placedKey(String world, int x, int y, int z) {
        return world + "|" + x + "|" + y + "|" + z;
    }

    public String placedMaterial(String world, int x, int y, int z) {
        return placedTagged.get(placedKey(world, x, y, z));
    }

    public void recordPlaced(final String world, final int x,
                             final int y, final int z,
                             final String material) {
        placedTagged.put(placedKey(world, x, y, z), material);
        queuePlaced(world, x, y, z, material);
    }

    public void removePlaced(final String world, final int x,
                             final int y, final int z) {
        if (placedTagged.remove(placedKey(world, x, y, z)) == null) return;
        queuePlaced(world, x, y, z, null);
    }

    /** Latest record/delete per block wins; refusal marks dirty. */
    private void queuePlaced(final String world, final int x,
                             final int y, final int z,
                             final String material) {
        String key = "placed:" + placedKey(world, x, y, z);
        if (!closed && writer.submitCoalesced(key,
                placedTask(world, x, y, z, material))) {
            dirty.remove(key);
        } else {
            dirty.add(key);
            warn("placed-block save not queued (queue full/closing): "
                    + key);
        }
    }

    private Runnable placedTask(final String world, final int x,
                                final int y, final int z,
                                final String material) {
        return new Runnable() { public void run() { try {
            if (material == null) {
                PreparedStatement p = conn.prepareStatement(
                        "DELETE FROM placed_tagged"
                        + " WHERE world=? AND x=? AND y=? AND z=?");
                p.setString(1, world); p.setInt(2, x); p.setInt(3, y);
                p.setInt(4, z);
                p.executeUpdate(); p.close();
            } else {
                PreparedStatement p = conn.prepareStatement(
                        "INSERT INTO placed_tagged VALUES(?,?,?,?,?)"
                        + " ON CONFLICT(world,x,y,z) DO UPDATE"
                        + " SET material=?");
                p.setString(1, world); p.setInt(2, x); p.setInt(3, y);
                p.setInt(4, z); p.setString(5, material);
                p.setString(6, material);
                p.executeUpdate(); p.close();
            }
        } catch (Exception e) {
            warn("placed-block save failed: " + e);
        } } };
    }

    /** Piston move: carry the record to the block's new home. */
    public void movePlaced(String world, int x, int y, int z,
                           int nx, int ny, int nz) {
        String material = placedTagged.remove(placedKey(world, x, y, z));
        if (material == null) return;
        removePlacedRow(world, x, y, z);
        recordPlaced(world, nx, ny, nz, material);
    }

    private void removePlacedRow(final String world, final int x,
                                 final int y, final int z) {
        queuePlaced(world, x, y, z, null);
    }

    // ---------- saves ----------

    /** Pending writes right now (bounded; see BoundedWriter). */
    public int pendingWrites() {
        return writer.pendingCount();
    }

    /** Bounded queue capacity. */
    public int writerCapacity() {
        return writer.capacity();
    }

    /**
     * Queue a state save (coalesced per player). False = queue
     * full/closing; memory stands, the key stays dirty and the next
     * save/flush retries the latest snapshot.
     */
    public boolean saveState(UUID u) {
        return queueCoalesced("state:" + u, stateTask(u));
    }

    /**
     * Ordered write + bounded wait. False at once when the queue is
     * full/closing (never run inline), false on timeout/failure.
     */
    public boolean saveStateSync(UUID u) {
        return awaitSync(stateTask(u), "saveStateSync");
    }

    /** Queue a backpack save (coalesced per player); see saveState. */
    public boolean saveBackpack(UUID u) {
        return queueCoalesced("backpack:" + u, backpackTask(u));
    }

    public boolean saveBackpackSync(UUID u) {
        return awaitSync(backpackTask(u), "saveBackpackSync");
    }

    private boolean queueCoalesced(String key, Runnable task) {
        if (!closed && writer.submitCoalesced(key, task)) {
            dirty.remove(key);
            return true;
        }
        dirty.add(key);
        warn(key + " save not queued: write queue full or closing"
                + " (in-memory state kept, retried on flush)");
        return false;
    }

    private boolean awaitSync(final Runnable task, String what) {
        if (closed) {
            warn(what + " refused: store closing");
            return false;
        }
        final CountDownLatch done = new CountDownLatch(1);
        boolean accepted = writer.submit(new Runnable() {
            public void run() {
                try { task.run(); } finally { done.countDown(); }
            }
        });
        if (!accepted) {
            warn(what + " refused: write queue full");
            return false;
        }
        try {
            if (!done.await(10, TimeUnit.SECONDS)) {
                warn(what + " did not confirm in time");
                return false;
            }
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            warn(what + " interrupted while waiting");
            return false;
        }
    }

    /**
     * Retry every dirty key with the latest in-memory snapshot, then
     * wait until every queued write has landed (bounded, 10s).
     * False = a dirty write still cannot queue or the drain timed
     * out; a true result never hides a refused write.
     */
    public boolean flush() {
        if (!requeueDirty()) return false;
        return writer.flush(10000L);
    }

    private boolean requeueDirty() {
        boolean allQueued = true;
        for (String key : new java.util.ArrayList<String>(dirty)) {
            Runnable task = dirtyTask(key);
            if (task == null) {
                dirty.remove(key);
                continue;
            }
            // Bypass the closed flag: close() sets it before the
            // final flush, and the writer itself refuses once it is
            // actually shutting down.
            if (writer.submitCoalesced(key, task)) {
                dirty.remove(key);
            } else {
                allQueued = false;
            }
        }
        return allQueued;
    }

    /** Latest-snapshot task for a dirty key, or null if obsolete. */
    private Runnable dirtyTask(String key) {
        try {
            if (key.startsWith("state:")) {
                return stateTask(UUID.fromString(key.substring(6)));
            }
            if (key.startsWith("backpack:")) {
                return backpackTask(UUID.fromString(key.substring(9)));
            }
            if (key.startsWith("placed:")) {
                String rest = key.substring(7);
                int zBar = rest.lastIndexOf('|');
                int yBar = rest.lastIndexOf('|', zBar - 1);
                int xBar = rest.lastIndexOf('|', yBar - 1);
                String world = rest.substring(0, xBar);
                int x = Integer.parseInt(rest.substring(xBar + 1, yBar));
                int y = Integer.parseInt(rest.substring(yBar + 1, zBar));
                int z = Integer.parseInt(rest.substring(zBar + 1));
                // Material from memory: absent = the delete stands.
                return placedTask(world, x, y, z,
                        placedTagged.get(rest));
            }
        } catch (Exception e) {
            warn("dropping unparseable dirty key " + key + ": " + e);
        }
        return null;
    }

    private Runnable stateTask(final UUID u) {
        final State s = state(u);
        final String perks, tiers, off, journal;
        final int slots;
        final long secondWind;
        synchronized (s) {
            // Legacy perks CSV keeps being written (owned ids) so a
            // downgrade still sees owned perks, at tier I.
            perks = PerkMath.serializeIds(s.perkTiers.keySet());
            tiers = PerkMath.serializeTiers(s.perkTiers);
            off = PerkMath.serializeIds(s.perksOff);
            journal = s.sellJournal == null ? "" : s.sellJournal;
            slots = s.backpackSlots;
            secondWind = s.secondWindLast;
        }
        return new Runnable() { public void run() { try {
            PreparedStatement p = conn.prepareStatement(
                    "INSERT INTO player_state(uuid,perks,"
                    + "backpack_slots,perk_tiers,"
                    + "perks_off,second_wind_last,sell_journal)"
                    + " VALUES(?,?,?,?,?,?,?)"
                    // Legacy pets/active_pet/crate_pending/boss_last
                    // columns in older shop.db files are NOT read or
                    // written: LotusPets/LotusChance/LotusWorld
                    // migrated them; the shop.db copies stay as the
                    // untouched migration source.
                    + " ON CONFLICT(uuid) DO UPDATE SET perks=?,"
                    + "backpack_slots=?,perk_tiers=?,"
                    + "perks_off=?,second_wind_last=?,sell_journal=?");
            p.setString(1, u.toString()); p.setString(2, perks);
            p.setInt(3, slots);
            p.setString(4, tiers); p.setString(5, off);
            p.setLong(6, secondWind); p.setString(7, journal);
            p.setString(8, perks); p.setInt(9, slots);
            p.setString(10, tiers);
            p.setString(11, off); p.setLong(12, secondWind);
            p.setString(13, journal);
            p.executeUpdate(); p.close();
        } catch (Exception e) { warn("saveState failed for " + u + ": " + e); } } };
    }

    private Runnable backpackTask(final UUID u) {
        final Map<Integer, String> copy =
                new HashMap<Integer, String>(backpackItems(u));
        return new Runnable() { public void run() {
            boolean autoCommit = true;
            try {
                autoCommit = conn.getAutoCommit();
                conn.setAutoCommit(false);
                PreparedStatement del = conn.prepareStatement(
                        "DELETE FROM backpack_items WHERE uuid=?");
                del.setString(1, u.toString()); del.executeUpdate(); del.close();
                PreparedStatement p = conn.prepareStatement(
                        "INSERT INTO backpack_items VALUES(?,?,?)");
                for (Map.Entry<Integer, String> e : copy.entrySet()) {
                    if (e.getValue() == null) continue;
                    p.setString(1, u.toString()); p.setInt(2, e.getKey().intValue());
                    p.setString(3, e.getValue()); p.executeUpdate();
                }
                p.close();
                conn.commit();
            } catch (Exception e) {
                warn("saveBackpack failed for " + u + ": " + e);
                try { conn.rollback(); } catch (Exception ignored) { }
            } finally {
                try { conn.setAutoCommit(autoCommit); } catch (Exception ignored) { }
            }
        } };
    }

    public void close() {
        if (closed) return;
        closed = true;
        // Final dirty retry + drain; writer.close drains again
        // before stopping the thread, so the connection is only
        // closed after the writer is done with it (or timed out).
        if (!flush()) {
            warn("close: writes still pending/dirty after flush; "
                    + dirty.size() + " dirty key(s) may be lost");
        }
        writer.close(10000L);
        try {
            conn.close();
        } catch (Exception e) {
            warn("close failed: " + e);
        }
    }
}
