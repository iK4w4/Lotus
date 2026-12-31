package io.github.ik4w4.lotus.skills;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import io.github.ik4w4.lotus.core.data.BoundedWriter;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.logging.Logger;

/**
 * Own SQLite file (plugins/LotusSkills/skills.db): server-bundled JDBC,
 * WAL, in-memory cache, single async writer, flush on disable. Separate
 * from Core so Skills can be removed without touching economy data.
 *
 * Threading: caches are concurrent + putIfAbsent, so async placeholder
 * reads cannot race the main thread into duplicate arrays; peek* reads
 * never create entries. The connection is only touched by the writer
 * thread after construction; close() drains before closing. Claim marks
 * are atomic set adds - the boolean is the double-collect gate.
 *
 * The writer queue is hard-bounded ({@link BoundedWriter}, 1024
 * pending, same as Core/Chance/Pets): submission never blocks and
 * never runs a write on the caller thread. Skill/state saves
 * coalesce per player+skill / per player; quest/daily marks coalesce
 * per claim key. When the queue is full (disk ~1024 writes behind):
 * a snapshot save is refused, memory stands, the key is marked
 * dirty and the next save / flush / disable retries the latest
 * snapshot; a quest/daily mark is refused and its in-memory mark is
 * rolled back, so the caller fails closed (no payout) and the
 * player can retry - a mark is never paid on while its row cannot
 * queue. flush() retries dirty keys first, so a true flush never
 * hides a refused write.
 */
public final class SkillsStore {
    public static final class State {
        public String job = "";
        public boolean xpfb = true, telekinesis = true, magnet = true;
        public int streak = 0;
        public long lastStreakDay = -1;
    }

    private final Connection conn;
    private final BoundedWriter writer;
    private final Logger log;
    private volatile boolean closed = false;
    /** Coalesced keys refused by a full queue; retried on flush. */
    private final Set<String> dirty =
            ConcurrentHashMap.newKeySet();
    /** Oldest refused prune bound; Long.MAX_VALUE = none. */
    private volatile long dirtyPruneBefore = Long.MAX_VALUE;
    private final Map<UUID, long[]> xp = new ConcurrentHashMap<UUID, long[]>();
    private final Map<UUID, int[]> claimed = new ConcurrentHashMap<UUID, int[]>();
    private final Map<UUID, State> states = new ConcurrentHashMap<UUID, State>();
    private final Set<String> questClaims = ConcurrentHashMap.newKeySet();
    private final Set<String> dailyBonus = ConcurrentHashMap.newKeySet();

    public SkillsStore(File file, Logger log) throws Exception {
        this.log = log;
        Class.forName("org.sqlite.JDBC");
        conn = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        Statement st = conn.createStatement();
        try {
            st.execute("PRAGMA journal_mode=WAL");
            st.execute("PRAGMA synchronous=NORMAL");
            st.execute("CREATE TABLE IF NOT EXISTS skill_xp(uuid TEXT,skill TEXT,xp INTEGER,claimed INTEGER,PRIMARY KEY(uuid,skill))");
            st.execute("CREATE TABLE IF NOT EXISTS player_state(uuid TEXT PRIMARY KEY,job TEXT,xpfb INTEGER,telekinesis INTEGER,magnet INTEGER,streak INTEGER,last_streak_day INTEGER)");
            st.execute("CREATE TABLE IF NOT EXISTS quest_claims(uuid TEXT,quest_key TEXT,period TEXT,PRIMARY KEY(uuid,quest_key,period))");
            st.execute("CREATE TABLE IF NOT EXISTS daily_bonus(uuid TEXT,skill TEXT,day INTEGER,PRIMARY KEY(uuid,skill,day))");
            ResultSet rs = st.executeQuery("SELECT uuid,skill,xp,claimed FROM skill_xp");
            while (rs.next()) {
                try {
                    UUID u = UUID.fromString(rs.getString(1));
                    Skill s = Skill.byKey(String.valueOf(rs.getString(2)));
                    if (s == null) continue;
                    xpArr(u)[s.ordinal()] = Math.max(0, rs.getLong(3));
                    claimedArr(u)[s.ordinal()] = Math.max(0, rs.getInt(4));
                } catch (Exception e) { log.warning("skills.db: skipped bad skill_xp row: " + e); }
            }
            rs = st.executeQuery("SELECT * FROM player_state");
            while (rs.next()) {
                try {
                    State s = new State();
                    s.job = rs.getString(2) == null ? "" : rs.getString(2);
                    s.xpfb = rs.getInt(3) != 0;
                    s.telekinesis = rs.getInt(4) != 0;
                    s.magnet = rs.getInt(5) != 0;
                    s.streak = Math.max(0, rs.getInt(6));
                    s.lastStreakDay = rs.getLong(7);
                    states.put(UUID.fromString(rs.getString(1)), s);
                } catch (Exception e) { log.warning("skills.db: skipped bad player_state row: " + e); }
            }
            rs = st.executeQuery("SELECT uuid,quest_key,period FROM quest_claims");
            while (rs.next()) questClaims.add(rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getString(3));
            rs = st.executeQuery("SELECT uuid,skill,day FROM daily_bonus");
            while (rs.next()) dailyBonus.add(rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getLong(3));
        } finally {
            st.close();
        }
        writer = new BoundedWriter("LotusSkills-DB", log);
    }

    /** Pending writes right now (bounded; see BoundedWriter). */
    public int pendingWrites() {
        return writer.pendingCount();
    }

    /** Bounded queue capacity. */
    public int writerCapacity() {
        return writer.capacity();
    }

    private void warn(String msg) {
        if (log != null) log.warning("skills.db " + msg);
    }

    /**
     * Queue a coalesced snapshot/mark write. False = queue
     * full/closing; the caller decides (dirty retry for snapshots,
     * mark rollback for claim gates).
     */
    private boolean queueCoalesced(String key, Runnable task) {
        return !closed && writer.submitCoalesced(key, task);
    }

    private long[] xpArr(UUID u) {
        long[] a = xp.get(u);
        if (a == null) {
            long[] fresh = new long[Skill.values().length];
            a = xp.putIfAbsent(u, fresh);
            if (a == null) a = fresh;
        }
        return a;
    }

    private int[] claimedArr(UUID u) {
        int[] a = claimed.get(u);
        if (a == null) {
            int[] fresh = new int[Skill.values().length];
            a = claimed.putIfAbsent(u, fresh);
            if (a == null) a = fresh;
        }
        return a;
    }

    public long getXp(UUID u, Skill s) { return xpArr(u)[s.ordinal()]; }

    /** Read without creating a cache entry (placeholder / offline safe). */
    public long peekXp(UUID u, Skill s) {
        long[] a = xp.get(u);
        return a == null ? 0 : a[s.ordinal()];
    }

    public int getClaimed(UUID u, Skill s) { return claimedArr(u)[s.ordinal()]; }

    public State state(UUID u) {
        State s = states.get(u);
        if (s == null) {
            State fresh = new State();
            s = states.putIfAbsent(u, fresh);
            if (s == null) s = fresh;
        }
        return s;
    }

    /** State without creating an entry; null when unknown. */
    public State peekState(UUID u) { return states.get(u); }

    public boolean questClaimed(UUID u, String key, String period) {
        return questClaims.contains(u + "|" + key + "|" + period);
    }

    /**
     * Update XP/claimed in memory and queue the snapshot (coalesced
     * per player+skill). False = queue full/closing; memory stands
     * and flush() retries the latest values before reporting true.
     */
    public boolean setXpClaimed(UUID u, Skill s, long x, int c) {
        xpArr(u)[s.ordinal()] = x;
        claimedArr(u)[s.ordinal()] = c;
        return saveSkill(u, s, x, c);
    }

    private boolean saveSkill(final UUID u, final Skill s,
                              final long x, final int c) {
        String key = "skill:" + u + ":" + s.key();
        if (queueCoalesced(key, skillTask(u, s, x, c))) {
            dirty.remove(key);
            return true;
        }
        dirty.add(key);
        warn("saveSkill not queued (queue full/closing): " + key);
        return false;
    }

    private Runnable skillTask(final UUID u, final Skill s,
                               final long x, final int c) {
        return new Runnable() {
            public void run() {
                try (PreparedStatement p = conn.prepareStatement(
                        "INSERT INTO skill_xp VALUES(?,?,?,?) ON CONFLICT(uuid,skill) DO UPDATE SET xp=?,claimed=?")) {
                    p.setString(1, u.toString()); p.setString(2, s.key());
                    p.setLong(3, x); p.setInt(4, c); p.setLong(5, x); p.setInt(6, c);
                    p.executeUpdate();
                } catch (Exception e) { warn("saveSkill failed: " + e); }
            }
        };
    }

    /**
     * Queue a player-state snapshot (coalesced per player). False =
     * queue full/closing; memory stands, flush() retries latest.
     */
    public boolean saveState(final UUID u) {
        String key = "state:" + u;
        if (queueCoalesced(key, stateTask(u))) {
            dirty.remove(key);
            return true;
        }
        dirty.add(key);
        warn("saveState not queued (queue full/closing): " + key);
        return false;
    }

    private Runnable stateTask(final UUID u) {
        State s = state(u);
        final String job = s.job;
        final boolean a = s.xpfb, b = s.telekinesis, c = s.magnet;
        final int streak = s.streak;
        final long day = s.lastStreakDay;
        return new Runnable() {
            public void run() {
                try (PreparedStatement p = conn.prepareStatement(
                        "INSERT INTO player_state VALUES(?,?,?,?,?,?,?) ON CONFLICT(uuid) DO UPDATE SET job=?,xpfb=?,telekinesis=?,magnet=?,streak=?,last_streak_day=?")) {
                    p.setString(1, u.toString()); p.setString(2, job);
                    p.setInt(3, a ? 1 : 0); p.setInt(4, b ? 1 : 0); p.setInt(5, c ? 1 : 0);
                    p.setInt(6, streak); p.setLong(7, day);
                    p.setString(8, job); p.setInt(9, a ? 1 : 0); p.setInt(10, b ? 1 : 0);
                    p.setInt(11, c ? 1 : 0); p.setInt(12, streak); p.setLong(13, day);
                    p.executeUpdate();
                } catch (Exception e) { warn("saveState failed: " + e); }
            }
        };
    }

    /**
     * Atomically mark a quest claimed. False = already claimed; callers
     * must not pay out. In-memory mark is immediate, DB write follows
     * async, so a same-tick second collect always loses.
     */
    public boolean tryMarkQuestClaimed(final UUID u, final String key, final String period) {
        String mark = u + "|" + key + "|" + period;
        if (!questClaims.add(mark)) return false;
        if (!queueCoalesced("quest:" + mark,
                questTask(u, key, period, true))) {
            // Row cannot queue: roll the mark back so the caller
            // fails closed (no payout) and the player can retry,
            // instead of paying on a claim that may never land.
            questClaims.remove(mark);
            warn("quest claim not queued (queue full/closing): " + mark);
            return false;
        }
        dirty.remove("quest:" + mark);
        return true;
    }

    private Runnable questTask(final UUID u, final String key,
                               final String period,
                               final boolean insert) {
        return new Runnable() {
            public void run() {
                try (PreparedStatement p = conn.prepareStatement(
                        insert
                                ? "INSERT OR IGNORE INTO quest_claims VALUES(?,?,?)"
                                : "DELETE FROM quest_claims WHERE uuid=? AND quest_key=? AND period=?")) {
                    p.setString(1, u.toString()); p.setString(2, key); p.setString(3, period);
                    p.executeUpdate();
                } catch (Exception e) { warn("quest claim write failed: " + e); }
            }
        };
    }

    /** Atomic daily-bonus gate; false when today's bonus was already used. */
    public boolean tryMarkDailyBonus(final UUID u, final Skill s, final long day) {
        final String mark = u + "|" + s.key() + "|" + day;
        if (!dailyBonus.add(mark)) return false;
        boolean queued = queueCoalesced("daily:" + mark,
                new Runnable() {
                    public void run() {
                        try (PreparedStatement p = conn.prepareStatement(
                                "INSERT OR IGNORE INTO daily_bonus VALUES(?,?,?)")) {
                            p.setString(1, u.toString()); p.setString(2, s.key()); p.setLong(3, day);
                            p.executeUpdate();
                        } catch (Exception e) { warn("daily bonus failed: " + e); }
                    }
                });
        if (!queued) {
            // No bonus on a mark that cannot queue; rolled back so
            // the next XP grant today can retry it.
            dailyBonus.remove(mark);
            warn("daily bonus not queued (queue full/closing): " + mark);
            return false;
        }
        return true;
    }

    /**
     * Drop stale daily-bonus rows and daily quest claims older than the
     * given epoch day (memory + DB) so both sets stay bounded. Weekly
     * claims are kept: small, and period math is ISO-week based.
     */
    public void pruneOld(final long beforeEpochDay) {
        dailyBonus.removeIf(new Predicate<String>() {
            public boolean test(String entry) {
                int i = entry.lastIndexOf('|');
                try { return Long.parseLong(entry.substring(i + 1)) < beforeEpochDay; }
                catch (Exception e) { return false; }
            }
        });
        questClaims.removeIf(new Predicate<String>() {
            public boolean test(String entry) {
                int i = entry.lastIndexOf('|');
                String period = entry.substring(i + 1);
                if (!period.startsWith("d")) return false;
                try { return Long.parseLong(period.substring(1)) < beforeEpochDay; }
                catch (Exception e) { return false; }
            }
        });
        if (closed || !writer.submit(pruneTask(beforeEpochDay))) {
            dirtyPruneBefore = Math.min(dirtyPruneBefore,
                    beforeEpochDay);
            warn("prune not queued (queue full/closing); "
                    + "retried on flush");
        }
    }

    private Runnable pruneTask(final long beforeEpochDay) {
        return new Runnable() {
            public void run() {
                try (PreparedStatement p = conn.prepareStatement(
                        "DELETE FROM daily_bonus WHERE day < ?")) {
                    p.setLong(1, beforeEpochDay);
                    p.executeUpdate();
                } catch (Exception e) { warn("prune failed: " + e); }
                // Daily quest claims too: memory-only pruning let the
                // rows resurrect on restart, so the set never shrank.
                try (PreparedStatement p = conn.prepareStatement(
                        "DELETE FROM quest_claims WHERE period LIKE 'd%'"
                        + " AND CAST(substr(period, 2) AS INTEGER) < ?")) {
                    p.setLong(1, beforeEpochDay);
                    p.executeUpdate();
                } catch (Exception e) { warn("prune failed: " + e); }
            }
        };
    }

    /**
     * Retry every dirty key with the latest in-memory snapshot, then
     * block until queued writes are done (bounded). False = a dirty
     * write still cannot queue or the queue did not drain in time:
     * callers whose anti-dupe contract is "mark on disk before
     * paying" must not pay on a false. A true result never hides a
     * refused write.
     */
    public boolean flush(long timeoutSeconds) {
        if (!requeueDirty()) {
            warn("flush: dirty writes still cannot queue");
            return false;
        }
        boolean drained = writer.flush(
                Math.max(0L, timeoutSeconds) * 1000L);
        if (!drained) {
            warn("flush timed out after " + timeoutSeconds + "s");
        }
        return drained;
    }

    private boolean requeueDirty() {
        boolean allQueued = true;
        if (dirtyPruneBefore != Long.MAX_VALUE) {
            // Bypass the closed flag: close() sets it before the
            // final flush; the writer refuses once shutting down.
            if (writer.submit(pruneTask(dirtyPruneBefore))) {
                dirtyPruneBefore = Long.MAX_VALUE;
            } else {
                allQueued = false;
            }
        }
        for (String key : new java.util.ArrayList<String>(dirty)) {
            Runnable task = dirtyTask(key);
            if (task == null) {
                dirty.remove(key);
                continue;
            }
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
            if (key.startsWith("skill:")) {
                String rest = key.substring(6);
                int bar = rest.lastIndexOf(':');
                UUID u = UUID.fromString(rest.substring(0, bar));
                Skill skill = Skill.byKey(rest.substring(bar + 1));
                if (skill == null) return null;
                return skillTask(u, skill, peekXp(u, skill),
                        claimedArr(u)[skill.ordinal()]);
            }
            if (key.startsWith("quest:")) {
                String mark = key.substring(6);
                String[] parts = mark.split("\\|", -1);
                if (parts.length != 3) return null;
                // Memory decides: still claimed = insert stands,
                // unmarked = the delete is what must land.
                return questTask(UUID.fromString(parts[0]), parts[1],
                        parts[2], questClaims.contains(mark));
            }
        } catch (Exception e) {
            warn("dropping unparseable dirty key " + key + ": " + e);
        }
        return null;
    }

    /**
     * Undo tryMarkQuestClaimed (collect aborted before anything
     * moved, e.g. the claim flush timed out). Memory first; the DB
     * delete coalesces under the same key as the insert, so a
     * still-pending insert is replaced by the delete and a landed
     * insert is deleted after it. A refused delete stays dirty and
     * flush()/close() retry it.
     */
    public void unmarkQuestClaimed(final UUID u, final String key,
                                   final String period) {
        String mark = u + "|" + key + "|" + period;
        questClaims.remove(mark);
        if (queueCoalesced("quest:" + mark,
                questTask(u, key, period, false))) {
            dirty.remove("quest:" + mark);
        } else {
            dirty.add("quest:" + mark);
            warn("quest unmark not queued (queue full/closing): "
                    + mark);
        }
    }

    public void close() {
        if (closed) return;
        closed = true;
        // Final dirty retry + drain; writer.close drains again
        // before stopping the thread, so the connection is only
        // closed after the writer is done with it (or timed out).
        if (!flush(10)) {
            warn("close: writes still pending/dirty after flush; "
                    + dirty.size() + " dirty key(s) may be lost");
        }
        writer.close(10000L);
        try { conn.close(); } catch (Exception e) { warn("close failed: " + e); }
    }
}
