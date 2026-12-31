package io.github.ik4w4.lotus.world;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.logging.Logger;

/**
 * Own SQLite file (plugins/LotusWorld/world.db): server-bundled JDBC,
 * WAL, cache, single async writer, flush on disable.
 * Tables: meta, npcs, claims, homes, player_state.
 */
public final class WorldStore {
    public static final class Loc {
        public String world; public double x, y, z; public float yaw, pitch;
        public Loc(String w, double x, double y, double z, float yaw, float pitch) {
            world = w; this.x = x; this.y = y; this.z = z; this.yaw = yaw; this.pitch = pitch;
        }
        public String encode() {
            return world + "|" + x + "|" + y + "|" + z + "|" + yaw + "|" + pitch;
        }
        public static Loc decode(String s) {
            if (s == null || s.isEmpty()) return null;
            String[] p = s.split("\\|");
            if (p.length < 6) return null;
            try {
                Loc loc = new Loc(p[0], Double.parseDouble(p[1]),
                        Double.parseDouble(p[2]), Double.parseDouble(p[3]),
                        Float.parseFloat(p[4]), Float.parseFloat(p[5]));
                // NaN/Infinity parse fine but teleporting there
                // corrupts the player; treat as no location.
                if (Double.isNaN(loc.x) || Double.isInfinite(loc.x)
                        || Double.isNaN(loc.y) || Double.isInfinite(loc.y)
                        || Double.isNaN(loc.z) || Double.isInfinite(loc.z)
                        || Float.isNaN(loc.yaw) || Float.isInfinite(loc.yaw)
                        || Float.isNaN(loc.pitch)
                        || Float.isInfinite(loc.pitch)) {
                    return null;
                }
                return loc;
            } catch (NumberFormatException e) { return null; }
        }
    }

    public static final class Npc {
        public int id; public String type; public Loc loc;
    }

    public static final class Claim {
        public int id; public UUID owner; public String world;
        public WorldMath.ClaimBox box; public long cost;
        public final Set<UUID> trusted =
                Collections.newSetFromMap(new ConcurrentHashMap<UUID, Boolean>());
    }

    public static final class State {
        public Loc back; public long backSetAt;
        public long lastDailyDay = -1; public int dailyStreak;
        public boolean kitGiven;
        /** Last boss summon/reward, epoch ms; 0 = never (cooldown). */
        public long bossLast = 0L;
        /** Boss Crate Keys earned offline (or while LotusChance
         *  was absent), delivered on join. No expiry: an earned
         *  key is kept, like the mod virtual key counter.
         *  Claim-once: decremented + saved before the item is
         *  given, so a crash/relog can never mint it twice. */
        public int pendingBossKeys = 0;
    }

    private final Connection conn;
    private final ExecutorService writer;
    private final Logger log;
    private volatile boolean closed;
    private final Map<String, String> meta = new ConcurrentHashMap<String, String>();
    public final List<Npc> npcs = new CopyOnWriteArrayList<Npc>();
    public final List<Claim> claims = new CopyOnWriteArrayList<Claim>();
    /**
     * Spatial index: "world:chunkX:chunkZ" -> claims overlapping that
     * chunk. claimAt() on hot events (fluid flow, pistons, explosions,
     * spawns) must not scan every claim on the server. Maintained on
     * load/add/remove; claim boxes never move after creation.
     */
    private final Map<String, List<Claim>> claimIndex =
            new ConcurrentHashMap<String, List<Claim>>();
    private final Map<UUID, Map<String, Loc>> homes =
            new ConcurrentHashMap<UUID, Map<String, Loc>>();
    private final Map<UUID, State> states = new ConcurrentHashMap<UUID, State>();
    private int nextNpcId = 1, nextClaimId = 1;

    public WorldStore(File file) throws Exception {
        this(file, Logger.getLogger("LotusWorld"));
    }

    public WorldStore(File file, Logger log) throws Exception {
        this.log = log;
        Class.forName("org.sqlite.JDBC");
        conn = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        Statement st = conn.createStatement();
        st.execute("PRAGMA journal_mode=WAL");
        st.execute("PRAGMA synchronous=NORMAL");
        st.execute("CREATE TABLE IF NOT EXISTS meta(k TEXT PRIMARY KEY,v TEXT)");
        st.execute("CREATE TABLE IF NOT EXISTS npcs(id INTEGER PRIMARY KEY,type TEXT,loc TEXT)");
        st.execute("CREATE TABLE IF NOT EXISTS claims(id INTEGER PRIMARY KEY,owner TEXT,"
                + "world TEXT,minx INTEGER,maxx INTEGER,minz INTEGER,maxz INTEGER,"
                + "cost INTEGER,trusted TEXT)");
        st.execute("CREATE TABLE IF NOT EXISTS homes(uuid TEXT,name TEXT,loc TEXT,"
                + "PRIMARY KEY(uuid,name))");
        st.execute("CREATE TABLE IF NOT EXISTS player_state(uuid TEXT PRIMARY KEY,"
                + "back TEXT,back_at INTEGER,last_daily INTEGER,streak INTEGER,kit INTEGER,"
                + "boss_last INTEGER)");
        // Boss cooldown column, added to older world.db files in place.
        ensureColumn(st, "player_state", "boss_last", "INTEGER");
        ensureColumn(st, "player_state", "pending_boss_keys", "INTEGER");
        ResultSet rs = st.executeQuery("SELECT k,v FROM meta");
        while (rs.next()) {
            String v = rs.getString(2);
            if (v != null) meta.put(rs.getString(1), v);
        }
        rs = st.executeQuery("SELECT id,type,loc FROM npcs");
        while (rs.next()) {
            Npc n = new Npc(); n.id = rs.getInt(1); n.type = rs.getString(2);
            n.loc = Loc.decode(rs.getString(3));
            if (n.loc != null) { npcs.add(n); nextNpcId = Math.max(nextNpcId, n.id + 1); }
        }
        rs = st.executeQuery("SELECT id,owner,world,minx,maxx,minz,maxz,cost,trusted FROM claims");
        while (rs.next()) {
            Claim c = new Claim(); c.id = rs.getInt(1);
            try { c.owner = UUID.fromString(rs.getString(2)); }
            catch (Exception bad) {
                log.warning("LotusWorld: skipping claim #" + c.id
                        + " with corrupt owner in world.db.");
                continue;
            }
            c.world = rs.getString(3);
            c.box = new WorldMath.ClaimBox(rs.getInt(4), rs.getInt(6),
                    rs.getInt(5), rs.getInt(7));
            c.cost = rs.getLong(8);
            String t = rs.getString(9);
            if (t != null) for (String s : t.split(",")) {
                if (!s.isEmpty()) try { c.trusted.add(UUID.fromString(s)); }
                        catch (IllegalArgumentException ignored) { }
            }
            claims.add(c); indexClaim(c);
            nextClaimId = Math.max(nextClaimId, c.id + 1);
        }
        rs = st.executeQuery("SELECT uuid,name,loc FROM homes");
        while (rs.next()) {
            UUID u;
            try { u = UUID.fromString(rs.getString(1)); }
            catch (Exception bad) { continue; }
            Map<String, Loc> m = homes.get(u);
            if (m == null) {
                m = new ConcurrentHashMap<String, Loc>(); homes.put(u, m);
            }
            Loc l = Loc.decode(rs.getString(3));
            if (l != null) m.put(rs.getString(2), l);
        }
        rs = st.executeQuery("SELECT uuid,back,back_at,last_daily,streak,kit,boss_last,pending_boss_keys FROM player_state");
        while (rs.next()) {
            State s = new State();
            s.back = Loc.decode(rs.getString(2)); s.backSetAt = rs.getLong(3);
            s.lastDailyDay = rs.getLong(4); s.dailyStreak = rs.getInt(5);
            s.kitGiven = rs.getInt(6) != 0;
            s.bossLast = Math.max(0L, rs.getLong(7));
            s.pendingBossKeys = Math.max(0, rs.getInt(8));
            try { states.put(UUID.fromString(rs.getString(1)), s); }
            catch (Exception bad) { /* corrupt row skipped, never crash */ }
        }
        st.close();
        writer = Executors.newSingleThreadExecutor(new ThreadFactory() {
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "LotusWorld-writer");
                t.setDaemon(true); return t;
            }
        });
    }

    /** ALTER TABLE ADD COLUMN when missing (older world.db files). */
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

    /**
     * One-way boss-cooldown import from LotusShop shop.db
     * player_state.boss_last (the boss feature moved here).
     * Only players with no boss cooldown here yet are imported, so
     * a later restart never overwrites World data with stale
     * shop.db values; the shop.db copy is left untouched as the
     * migration source. Returns rows imported.
     */
    public synchronized int migrateBossFromShopDb(File shopDb) {
        if (shopDb == null || !shopDb.isFile()) return 0;
        int imported = 0;
        Connection other = null;
        try {
            other = DriverManager.getConnection(
                    "jdbc:sqlite:" + shopDb.getAbsolutePath());
            Statement st = other.createStatement();
            ResultSet cols = st.executeQuery(
                    "PRAGMA table_info(player_state)");
            boolean hasBossLast = false;
            while (cols.next()) {
                if ("boss_last".equals(cols.getString(2))) {
                    hasBossLast = true;
                }
            }
            cols.close();
            if (!hasBossLast) {
                st.close();
                return 0;
            }
            ResultSet rs = st.executeQuery(
                    "SELECT uuid,boss_last FROM player_state"
                    + " WHERE boss_last > 0");
            while (rs.next()) {
                UUID uuid;
                try { uuid = UUID.fromString(rs.getString(1)); }
                catch (Exception bad) { continue; }
                long bossLast = rs.getLong(2);
                State existing = states.get(uuid);
                if (existing != null && existing.bossLast > 0) {
                    continue; // World data wins, never overwritten
                }
                State state = state(uuid);
                state.bossLast = bossLast;
                saveState(uuid);
                imported++;
            }
            rs.close(); st.close();
        } catch (Exception e) {
            log.warning("LotusWorld boss shop.db migration skipped: "
                    + e.getMessage());
            return imported;
        } finally {
            if (other != null) {
                try { other.close(); } catch (Exception ignored) { }
            }
        }
        if (imported > 0) {
            flushSync();
            log.info("LotusWorld migrated " + imported
                    + " boss cooldown row(s) from LotusShop shop.db.");
        }
        return imported;
    }

    /** Async write; after close() writes are dropped with a warning,
     *  never a RejectedExecutionException into a command. */
    private void enqueue(Runnable task) {
        if (closed) {
            log.warning("LotusWorld DB write after close dropped.");
            return;
        }
        try {
            writer.execute(task);
        } catch (java.util.concurrent.RejectedExecutionException e) {
            log.warning("LotusWorld DB writer rejected a write: "
                    + e.getMessage());
        }
    }

    /** Block until queued writes land (bounded). Money-critical
     *  transitions (daily claim mark, claim buy/remove) flush before
     *  coins move so a crash cannot pay twice or resurrect a claim. */
    public void flushSync() {
        if (closed) return;
        final java.util.concurrent.CountDownLatch latch =
                new java.util.concurrent.CountDownLatch(1);
        try {
            writer.execute(new Runnable() {
                public void run() { latch.countDown(); }
            });
            if (!latch.await(10, TimeUnit.SECONDS)) {
                log.warning("LotusWorld DB flush timed out.");
            }
        } catch (Exception e) {
            log.warning("LotusWorld DB flush failed: " + e.getMessage());
        }
    }

    public String meta(String k) { return meta.get(k); }
    public void setMeta(final String k, final String v) {
        if (v == null) meta.remove(k); else meta.put(k, v);
        enqueue(new Runnable() { public void run() { try {
            if (v == null) {
                PreparedStatement p = conn.prepareStatement("DELETE FROM meta WHERE k=?");
                p.setString(1, k); p.executeUpdate(); p.close();
            } else {
                PreparedStatement p = conn.prepareStatement(
                        "INSERT INTO meta VALUES(?,?) ON CONFLICT(k) DO UPDATE SET v=?");
                p.setString(1, k); p.setString(2, v); p.setString(3, v);
                p.executeUpdate(); p.close();
            }
        } catch (Exception e) { log.warning("LotusWorld DB write failed: "
                    + e.getMessage()); } } });
    }

    public synchronized Npc addNpc(String type, Loc loc) {
        final Npc n = new Npc(); n.id = nextNpcId++; n.type = type; n.loc = loc;
        npcs.add(n);
        enqueue(new Runnable() { public void run() { try {
            PreparedStatement p = conn.prepareStatement("INSERT INTO npcs VALUES(?,?,?)");
            p.setInt(1, n.id); p.setString(2, n.type); p.setString(3, n.loc.encode());
            p.executeUpdate(); p.close();
        } catch (Exception e) { log.warning("LotusWorld DB write failed: "
                    + e.getMessage()); } } });
        return n;
    }

    /** Move an existing NPC (lobby wizard setnpc/npcring/config sync). */
    public synchronized boolean updateNpc(final int id, final Loc loc) {
        for (Npc n : npcs) if (n.id == id) {
            n.loc = loc;
            final String type = n.type;
            enqueue(new Runnable() { public void run() { try {
                PreparedStatement p = conn.prepareStatement(
                        "INSERT INTO npcs VALUES(?,?,?) ON CONFLICT(id)"
                        + " DO UPDATE SET type=?, loc=?");
                p.setInt(1, id); p.setString(2, type);
                p.setString(3, loc.encode());
                p.setString(4, type); p.setString(5, loc.encode());
                p.executeUpdate(); p.close();
            } catch (Exception e) { log.warning("LotusWorld DB write failed: "
                        + e.getMessage()); } } });
            return true;
        }
        return false;
    }

    public synchronized boolean removeNpc(final int id) {
        for (int i = 0; i < npcs.size(); i++) if (npcs.get(i).id == id) {
            npcs.remove(i);
            enqueue(new Runnable() { public void run() { try {
                PreparedStatement p = conn.prepareStatement("DELETE FROM npcs WHERE id=?");
                p.setInt(1, id); p.executeUpdate(); p.close();
            } catch (Exception e) { log.warning("LotusWorld DB write failed: "
                    + e.getMessage()); } } });
            return true;
        }
        return false;
    }

    public synchronized Claim addClaim(UUID owner, String world,
                                       WorldMath.ClaimBox box, long cost) {
        final Claim c = new Claim(); c.id = nextClaimId++; c.owner = owner;
        c.world = world; c.box = box; c.cost = cost;
        claims.add(c); indexClaim(c); saveClaim(c);
        return c;
    }

    public void saveClaim(final Claim c) {
        final StringBuilder t = new StringBuilder();
        for (UUID u : c.trusted) { if (t.length() > 0) t.append(','); t.append(u); }
        enqueue(new Runnable() { public void run() { try {
            PreparedStatement p = conn.prepareStatement(
                    "INSERT INTO claims VALUES(?,?,?,?,?,?,?,?,?) ON CONFLICT(id) DO UPDATE"
                    + " SET trusted=?");
            p.setInt(1, c.id); p.setString(2, c.owner.toString()); p.setString(3, c.world);
            p.setInt(4, c.box.minX); p.setInt(5, c.box.maxX);
            p.setInt(6, c.box.minZ); p.setInt(7, c.box.maxZ);
            p.setLong(8, c.cost); p.setString(9, t.toString()); p.setString(10, t.toString());
            p.executeUpdate(); p.close();
        } catch (Exception e) { log.warning("LotusWorld DB write failed: "
                    + e.getMessage()); } } });
    }

    public synchronized boolean removeClaim(final int id) {
        for (int i = 0; i < claims.size(); i++) if (claims.get(i).id == id) {
            deindexClaim(claims.get(i));
            claims.remove(i);
            enqueue(new Runnable() { public void run() { try {
                PreparedStatement p = conn.prepareStatement("DELETE FROM claims WHERE id=?");
                p.setInt(1, id); p.executeUpdate(); p.close();
            } catch (Exception e) { log.warning("LotusWorld DB write failed: "
                    + e.getMessage()); } } });
            return true;
        }
        return false;
    }

    private static String chunkKey(String world, int chunkX, int chunkZ) {
        return world + ":" + chunkX + ":" + chunkZ;
    }

    private void indexClaim(Claim c) {
        if (c.world == null || c.box == null) return;
        for (int cx = c.box.minX >> 4; cx <= (c.box.maxX >> 4); cx++) {
            for (int cz = c.box.minZ >> 4; cz <= (c.box.maxZ >> 4); cz++) {
                String key = chunkKey(c.world, cx, cz);
                List<Claim> list = claimIndex.get(key);
                if (list == null) {
                    list = new CopyOnWriteArrayList<Claim>();
                    List<Claim> raced = claimIndex.putIfAbsent(key, list);
                    if (raced != null) list = raced;
                }
                if (!list.contains(c)) list.add(c);
            }
        }
    }

    private void deindexClaim(Claim c) {
        if (c.world == null || c.box == null) return;
        for (int cx = c.box.minX >> 4; cx <= (c.box.maxX >> 4); cx++) {
            for (int cz = c.box.minZ >> 4; cz <= (c.box.maxZ >> 4); cz++) {
                List<Claim> list = claimIndex.get(
                        chunkKey(c.world, cx, cz));
                if (list != null) list.remove(c);
            }
        }
    }

    /** Claim containing a block position, or null. Chunk-indexed. */
    public Claim claimAt(String world, int x, int z) {
        if (world == null) return null;
        List<Claim> list = claimIndex.get(
                chunkKey(world, x >> 4, z >> 4));
        if (list == null) return null;
        for (Claim c : list) {
            if (c.box.contains(x, z)) return c;
        }
        return null;
    }

    /** Unique claims overlapping chunks within buffer blocks of a point. */
    public List<Claim> claimsNear(String world, int x, int z, int buffer) {
        List<Claim> out = new ArrayList<Claim>();
        if (world == null) return out;
        int b = Math.max(0, Math.min(64, buffer));
        java.util.Set<Integer> seen = new java.util.HashSet<Integer>();
        for (int cx = (x - b) >> 4; cx <= ((x + b) >> 4); cx++) {
            for (int cz = (z - b) >> 4; cz <= ((z + b) >> 4); cz++) {
                List<Claim> list = claimIndex.get(chunkKey(world, cx, cz));
                if (list == null) continue;
                for (Claim c : list) {
                    if (seen.add(Integer.valueOf(c.id))) out.add(c);
                }
            }
        }
        return out;
    }

    /** Copy, so callers can iterate while another thread writes. */
    public Map<String, Loc> homes(UUID u) {
        Map<String, Loc> m = homes.get(u);
        return m == null ? new HashMap<String, Loc>()
                : new HashMap<String, Loc>(m);
    }

    private Map<String, Loc> homesLive(UUID u) {
        Map<String, Loc> m = homes.get(u);
        if (m == null) {
            m = new ConcurrentHashMap<String, Loc>();
            Map<String, Loc> raced = homes.putIfAbsent(u, m);
            if (raced != null) m = raced;
        }
        return m;
    }

    public void saveHome(final UUID u, final String name, final Loc loc) {
        if (loc == null) homesLive(u).remove(name); else homesLive(u).put(name, loc);
        enqueue(new Runnable() { public void run() { try {
            if (loc == null) {
                PreparedStatement p = conn.prepareStatement(
                        "DELETE FROM homes WHERE uuid=? AND name=?");
                p.setString(1, u.toString()); p.setString(2, name);
                p.executeUpdate(); p.close();
            } else {
                PreparedStatement p = conn.prepareStatement(
                        "INSERT INTO homes VALUES(?,?,?) ON CONFLICT(uuid,name)"
                        + " DO UPDATE SET loc=?");
                p.setString(1, u.toString()); p.setString(2, name);
                p.setString(3, loc.encode()); p.setString(4, loc.encode());
                p.executeUpdate(); p.close();
            }
        } catch (Exception e) { log.warning("LotusWorld DB write failed: "
                    + e.getMessage()); } } });
    }

    public State state(UUID u) {
        State s = states.get(u);
        if (s == null) {
            s = new State();
            State raced = states.putIfAbsent(u, s);
            if (raced != null) s = raced;
        }
        return s;
    }

    public void saveState(final UUID u) {
        final State s = state(u);
        final String back = s.back == null ? null : s.back.encode();
        final long at = s.backSetAt, daily = s.lastDailyDay;
        final int streak = s.dailyStreak, kit = s.kitGiven ? 1 : 0;
        final long bossLast = s.bossLast;
        final int pendingKeys = Math.max(0, s.pendingBossKeys);
        enqueue(new Runnable() { public void run() { try {
            PreparedStatement p = conn.prepareStatement(
                    "INSERT INTO player_state(uuid,back,back_at,last_daily,"
                    + "streak,kit,boss_last,pending_boss_keys)"
                    + " VALUES(?,?,?,?,?,?,?,?)"
                    + " ON CONFLICT(uuid) DO UPDATE"
                    + " SET back=?,back_at=?,last_daily=?,streak=?,kit=?,"
                    + "boss_last=?,pending_boss_keys=?");
            p.setString(1, u.toString()); p.setString(2, back); p.setLong(3, at);
            p.setLong(4, daily); p.setInt(5, streak); p.setInt(6, kit);
            p.setLong(7, bossLast); p.setInt(8, pendingKeys);
            p.setString(9, back); p.setLong(10, at); p.setLong(11, daily);
            p.setInt(12, streak); p.setInt(13, kit);
            p.setLong(14, bossLast); p.setInt(15, pendingKeys);
            p.executeUpdate(); p.close();
        } catch (Exception e) { log.warning("LotusWorld DB write failed: "
                    + e.getMessage()); } } });
    }

    /** Flush every queued write, checkpoint WAL, then close. */
    public void close() {
        closed = true;
        writer.shutdown();
        boolean drained = false;
        try { drained = writer.awaitTermination(10, TimeUnit.SECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        if (!drained) {
            log.warning("LotusWorld DB writer did not drain in 10s; "
                    + "last writes may be lost.");
            writer.shutdownNow();
        }
        try {
            Statement st = conn.createStatement();
            st.execute("PRAGMA wal_checkpoint(TRUNCATE)");
            st.close();
        } catch (Exception e) {
            log.warning("LotusWorld WAL checkpoint failed: " + e.getMessage());
        }
        try { conn.close(); } catch (Exception e) {
            log.warning("LotusWorld DB close failed: " + e.getMessage());
        }
    }
}
