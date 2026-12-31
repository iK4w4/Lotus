package io.github.ik4w4.lotus.chance;

import io.github.ik4w4.lotus.core.data.BoundedWriter;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Own SQLite file (plugins/LotusChance/chance.db) for tiered crates +
 * gambling, separate from shop.db so this feature can be removed
 * without touching shop/perk/backpack data.
 *
 * Persistence: state is loaded into memory at enable (small co-op
 * scale) and memory is authoritative in-session; every write queues
 * on one bounded async writer ({@link BoundedWriter}, WAL,
 * synchronous=NORMAL) in submission order. No caller thread - above
 * all the main thread - waits on disk or fsync for a save, and the
 * queue can never grow without bound: when it is full, a new bet is
 * refused before any Coins move (journalPrepare returns -1) and
 * state saves report false while the in-memory state stands. The
 * writer drains on disable. A crash in the short async window can
 * lose the last queued transitions together; it cannot pay a bet
 * twice, because the journal claim is decided in memory under lock
 * and the settle write is one ordered transaction.
 *
 * Tables:
 *   crate_state(uuid, tier, streak, last_loot, opens)
 *     pity non-rare streak + last won loot id per player per tier.
 *   gamble_stats(uuid, game, plays, wins, wagered, returned)
 *   gamble_daily(uuid, day, wagered, returned)  day = yyyyMMdd local
 *   gamble_journal(id, uuid, game, bet, payout, status, detail,
 *                  created_ms)
 *     One row per placed bet, outcome fixed before the animation.
 *     Status flow PREPARED -> FUNDED -> SETTLED, or PREPARED ->
 *     VOID on recovery (see ChanceMath journal states). Settling
 *     claims FUNDED -> SETTLED in memory exactly once; the queued
 *     write repeats the claim as a conditional UPDATE inside the
 *     same transaction as the stats/daily update.
 *   jackpot(id=1, pool)  progressive pool, survives restarts.
 *   chance_meta(key, value)  admin per-game toggles.
 *   player_state(uuid, crate_pending, boss_last)  legacy pending.
 */
public final class ChanceStore {
    public static final class CrateState {
        public int streak;
        public String lastLoot = "";
        public long opens;
        CrateState copy() {
            CrateState out = new CrateState();
            out.streak = streak;
            out.lastLoot = lastLoot;
            out.opens = opens;
            return out;
        }
    }

    public static final class Stats {
        public long plays;
        public long wins;
        public long wagered;
        public long returned;
        public long net() { return returned - wagered; }
        public long losses() { return plays - wins; }
        Stats copy() {
            Stats out = new Stats();
            out.plays = plays;
            out.wins = wins;
            out.wagered = wagered;
            out.returned = returned;
            return out;
        }
    }

    public static final class JournalEntry {
        public long id;
        public UUID uuid;
        public String game;
        public long bet;
        public long payout;
        public String status;
        public String detail = "";
        public long createdMs;
        /** Win = payout beats the bet (a pair return under stake is
         *  a partial loss, counted as a loss in stats). */
        public boolean won() { return payout > bet; }
        JournalEntry copy() {
            JournalEntry out = new JournalEntry();
            out.id = id;
            out.uuid = uuid;
            out.game = game;
            out.bet = bet;
            out.payout = payout;
            out.status = status;
            out.detail = detail;
            out.createdMs = createdMs;
            return out;
        }
    }

    /**
     * In-memory session totals (since join; cleared on quit).
     * Crate net is value minus key price (the buy price, so an
     * earned key still counts its opportunity cost); gamble net
     * is payout minus bet. Combined net is what the hubs and the
     * reality check show.
     */
    public static final class Session {
        public long plays;
        public long cratePlays;
        public long gamblePlays;
        public long crateNet;
        public long gambleNet;
        public long net() { return crateNet + gambleNet; }
        Session copy() {
            Session out = new Session();
            out.plays = plays; out.cratePlays = cratePlays;
            out.gamblePlays = gamblePlays;
            out.crateNet = crateNet; out.gambleNet = gambleNet;
            return out;
        }
    }

    /** Legacy crate pending (was shop.db player_state). */
    public static final class PlayerState {
        public volatile String cratePending = "";
    }

    private final Connection conn;
    private final Logger logger;
    private final BoundedWriter writer;
    private boolean closed = false;

    // In-memory authoritative state, all guarded by `this`.
    private final Map<UUID, PlayerState> playerStates =
            new HashMap<UUID, PlayerState>();
    /** UUIDs with a player_state row on disk or queued: migration
     *  must never overwrite these with stale shop.db values. */
    private final Set<UUID> knownPlayerRows = new HashSet<UUID>();
    private final Map<String, CrateState> crateStates =
            new HashMap<String, CrateState>();
    private final Map<UUID, Map<String, Stats>> statsByPlayer =
            new HashMap<UUID, Map<String, Stats>>();
    /** uuid -> day -> [wagered, returned]; recent days only. */
    private final Map<UUID, Map<Integer, long[]>> dailyByPlayer =
            new HashMap<UUID, Map<Integer, long[]>>();
    /** Open (PREPARED/FUNDED) journal entries by id. Terminal
     *  entries leave the map: exactly-once is the removal. */
    private final Map<Long, JournalEntry> openJournal =
            new HashMap<Long, JournalEntry>();
    /** Write capacity held per open bet, so fund/settle/void/pool
     *  writes can never be refused after Coins already moved. */
    private final Map<Long, BoundedWriter.Reservation> journalWrites =
            new HashMap<Long, BoundedWriter.Reservation>();
    private final Map<String, Boolean> meta =
            new HashMap<String, Boolean>();
    /** uuid -> day -> [opens, keyValue, returned] (crate daily). */
    private final Map<UUID, Map<Integer, long[]>> crateDailyByPlayer =
            new HashMap<UUID, Map<Integer, long[]>>();
    private final Map<UUID, Session> sessions =
            new HashMap<UUID, Session>();
    private long nextJournalId = 1L;
    private boolean jackpotLoaded = false;
    private long jackpotPool = 0L;

    public ChanceStore(File file, Logger logger) throws Exception {
        this.logger = logger;
        Class.forName("org.sqlite.JDBC");
        conn = DriverManager.getConnection(
                "jdbc:sqlite:" + file.getAbsolutePath());
        Statement st = conn.createStatement();
        st.execute("PRAGMA journal_mode=WAL");
        st.execute("PRAGMA synchronous=NORMAL");
        st.execute("PRAGMA busy_timeout=5000");
        st.execute("CREATE TABLE IF NOT EXISTS crate_state("
                + "uuid TEXT,tier TEXT,streak INTEGER,last_loot TEXT,"
                + "opens INTEGER,PRIMARY KEY(uuid,tier))");
        st.execute("CREATE TABLE IF NOT EXISTS gamble_stats("
                + "uuid TEXT,game TEXT,plays INTEGER,wins INTEGER,"
                + "wagered INTEGER,returned INTEGER,"
                + "PRIMARY KEY(uuid,game))");
        st.execute("CREATE TABLE IF NOT EXISTS gamble_daily("
                + "uuid TEXT,day INTEGER,wagered INTEGER,"
                + "returned INTEGER,PRIMARY KEY(uuid,day))");
        st.execute("CREATE TABLE IF NOT EXISTS gamble_journal("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,uuid TEXT,"
                + "game TEXT,bet INTEGER,payout INTEGER,status TEXT,"
                + "detail TEXT,created_ms INTEGER)");
        st.execute("CREATE TABLE IF NOT EXISTS jackpot("
                + "id INTEGER PRIMARY KEY,pool INTEGER)");
        st.execute("CREATE TABLE IF NOT EXISTS chance_meta("
                + "key TEXT PRIMARY KEY,value TEXT)");
        st.execute("CREATE TABLE IF NOT EXISTS crate_daily("
                + "uuid TEXT,day INTEGER,opens INTEGER,"
                + "key_value INTEGER,returned INTEGER,"
                + "PRIMARY KEY(uuid,day))");
        st.execute("CREATE TABLE IF NOT EXISTS player_state("
                + "uuid TEXT PRIMARY KEY,crate_pending TEXT,boss_last INTEGER)");
        st.close();
        preload();
        writer = new BoundedWriter("LotusChance-DB", logger);
    }

    /** Enable-time load; after this, reads never touch disk. */
    private void preload() throws Exception {
        Statement st = conn.createStatement();
        ResultSet rs = st.executeQuery(
                "SELECT uuid,tier,streak,last_loot,opens FROM crate_state");
        while (rs.next()) {
            UUID uuid = parseUuid(rs.getString(1));
            if (uuid == null || rs.getString(2) == null) continue;
            CrateState state = new CrateState();
            state.streak = Math.max(0, rs.getInt(3));
            state.lastLoot = rs.getString(4) == null ? "" : rs.getString(4);
            state.opens = Math.max(0L, rs.getLong(5));
            crateStates.put(crateKey(uuid, rs.getString(2)), state);
        }
        rs.close();
        rs = st.executeQuery("SELECT uuid,game,plays,wins,wagered,returned"
                + " FROM gamble_stats");
        while (rs.next()) {
            UUID uuid = parseUuid(rs.getString(1));
            if (uuid == null || rs.getString(2) == null) continue;
            Stats stats = new Stats();
            stats.plays = rs.getLong(3);
            stats.wins = rs.getLong(4);
            stats.wagered = rs.getLong(5);
            stats.returned = rs.getLong(6);
            statsMap(uuid).put(rs.getString(2), stats);
        }
        rs.close();
        // Daily rows: only the recent window is ever queried (today's
        // net loss, plus a settle landing a day or two late). Older
        // rows stay on disk; the writer's upsert still increments
        // them correctly if an old bet settles after a restart.
        int cutoff = dayMinus(7);
        PreparedStatement daily = conn.prepareStatement(
                "SELECT uuid,day,wagered,returned FROM gamble_daily"
                + " WHERE day>=?");
        daily.setInt(1, cutoff);
        rs = daily.executeQuery();
        while (rs.next()) {
            UUID uuid = parseUuid(rs.getString(1));
            if (uuid == null) continue;
            dailyMap(uuid).put(Integer.valueOf(rs.getInt(2)),
                    new long[]{rs.getLong(3), rs.getLong(4)});
        }
        rs.close(); daily.close();
        PreparedStatement crateDaily = conn.prepareStatement(
                "SELECT uuid,day,opens,key_value,returned"
                + " FROM crate_daily WHERE day>=?");
        crateDaily.setInt(1, cutoff);
        rs = crateDaily.executeQuery();
        while (rs.next()) {
            UUID uuid = parseUuid(rs.getString(1));
            if (uuid == null) continue;
            crateDailyMap(uuid).put(Integer.valueOf(rs.getInt(2)),
                    new long[]{rs.getLong(3), rs.getLong(4),
                            rs.getLong(5)});
        }
        rs.close(); crateDaily.close();
        rs = st.executeQuery("SELECT COALESCE(MAX(id),0) FROM gamble_journal");
        if (rs.next()) nextJournalId = rs.getLong(1) + 1L;
        rs.close();
        rs = st.executeQuery("SELECT id,uuid,game,bet,payout,status,detail,"
                + "created_ms FROM gamble_journal WHERE status IN ('"
                + ChanceMath.JOURNAL_PREPARED + "','"
                + ChanceMath.JOURNAL_FUNDED + "') ORDER BY id");
        while (rs.next()) {
            try {
                JournalEntry entry = readEntry(rs);
                openJournal.put(Long.valueOf(entry.id), entry);
            } catch (Exception bad) {
                warn("bad journal row skipped: " + bad);
            }
        }
        rs.close();
        rs = st.executeQuery("SELECT pool FROM jackpot WHERE id=1");
        if (rs.next()) {
            jackpotLoaded = true;
            jackpotPool = Math.max(0L, rs.getLong(1));
        }
        rs.close();
        rs = st.executeQuery("SELECT key,value FROM chance_meta");
        while (rs.next()) {
            if ("true".equals(rs.getString(2))) {
                meta.put(rs.getString(1), Boolean.TRUE);
            } else if ("false".equals(rs.getString(2))) {
                meta.put(rs.getString(1), Boolean.FALSE);
            }
        }
        rs.close();
        rs = st.executeQuery("SELECT uuid,crate_pending FROM player_state");
        while (rs.next()) {
            UUID uuid = parseUuid(rs.getString(1));
            if (uuid == null) continue;
            PlayerState state = new PlayerState();
            state.cratePending = rs.getString(2) == null ? "" : rs.getString(2);
            playerStates.put(uuid, state);
            knownPlayerRows.add(uuid);
        }
        rs.close();
        st.close();
    }

    private static UUID parseUuid(String raw) {
        if (raw == null) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static int dayMinus(int days) {
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_MONTH, -days);
        return cal.get(Calendar.YEAR) * 10000
                + (cal.get(Calendar.MONTH) + 1) * 100
                + cal.get(Calendar.DAY_OF_MONTH);
    }

    private void warn(String msg) {
        if (logger != null) logger.warning("LotusChance store: " + msg);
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
        return !closed && writer.canAcceptCoalesced("pending:" + uuid);
    }

    /** Wait for queued writes to land (bounded). Disable/tests only. */
    public boolean flushWrites(long timeoutMs) {
        return writer.flush(timeoutMs);
    }

    private boolean enqueue(Runnable task, String what) {
        if (writer.submit(task)) return true;
        warn(what + " not queued: write queue full or closing "
                + "(in-memory state stands)");
        return false;
    }

    // ---------- crate pity / duplicate state ----------
    private static String crateKey(UUID uuid, String tier) {
        return uuid + "|" + tier;
    }

    public synchronized CrateState crateState(UUID uuid, String tier) {
        CrateState state = crateStates.get(crateKey(uuid, tier));
        return state == null ? new CrateState() : state.copy();
    }

    /** Record one open: new streak, last loot id, opens + 1. */
    public synchronized void recordCrateOpen(final UUID uuid,
                                             final String tier,
                                             int newStreak,
                                             String lootId) {
        String key = crateKey(uuid, tier);
        CrateState state = crateStates.get(key);
        if (state == null) {
            state = new CrateState();
            crateStates.put(key, state);
        }
        state.streak = Math.max(0, newStreak);
        state.lastLoot = lootId == null ? "" : lootId;
        state.opens++;
        final int streak = state.streak;
        final String loot = state.lastLoot;
        final long opens = state.opens;
        writer.submitCoalesced("crate:" + key, new Runnable() {
            @Override
            public void run() {
                try {
                    PreparedStatement p = conn.prepareStatement(
                            "INSERT INTO crate_state(uuid,tier,streak,"
                            + "last_loot,opens) VALUES(?,?,?,?,?)"
                            + " ON CONFLICT(uuid,tier) DO UPDATE SET"
                            + " streak=?,last_loot=?,opens=?");
                    p.setString(1, uuid.toString());
                    p.setString(2, tier);
                    p.setInt(3, streak);
                    p.setString(4, loot);
                    p.setLong(5, opens);
                    p.setInt(6, streak);
                    p.setString(7, loot);
                    p.setLong(8, opens);
                    p.executeUpdate(); p.close();
                } catch (Exception e) {
                    warn("recordCrateOpen write failed: " + e);
                }
            }
        });
    }

    public synchronized void resetCrateState(final UUID uuid) {
        crateDailyByPlayer.remove(uuid);
        String prefix = uuid + "|";
        List<String> keys = new ArrayList<String>();
        for (String key : crateStates.keySet()) {
            if (key.startsWith(prefix)) keys.add(key);
        }
        for (String key : keys) crateStates.remove(key);
        enqueue(new Runnable() {
            @Override
            public void run() {
                try {
                    PreparedStatement p = conn.prepareStatement(
                            "DELETE FROM crate_state WHERE uuid=?");
                    p.setString(1, uuid.toString());
                    p.executeUpdate(); p.close();
                    p = conn.prepareStatement(
                            "DELETE FROM crate_daily WHERE uuid=?");
                    p.setString(1, uuid.toString());
                    p.executeUpdate(); p.close();
                } catch (Exception e) {
                    warn("resetCrateState write failed: " + e);
                }
            }
        }, "resetCrateState");
    }

    // ---------- gambling journal ----------
    /**
     * Reserve the PREPARED journal entry (outcome already rolled)
     * and queue its insert. Returns the entry id, or -1 when the
     * bounded queue cannot take the bet's writes (caller must not
     * deduct). Capacity for the whole bet lifecycle (insert, pool,
     * payout, fund, settle/void) is HELD as a reservation, so no
     * later write in the sequence can be refused after the bet was
     * deducted.
     */
    public synchronized long journalPrepare(UUID uuid, String game,
                                            long bet, long payout,
                                            String detail) {
        BoundedWriter.Reservation reservation =
                closed ? null : writer.tryReserve(6);
        if (reservation == null) {
            warn("journalPrepare refused: write queue full or closing");
            return -1L;
        }
        final JournalEntry entry = new JournalEntry();
        entry.id = nextJournalId++;
        entry.uuid = uuid;
        entry.game = game;
        entry.bet = bet;
        entry.payout = payout;
        entry.status = ChanceMath.JOURNAL_PREPARED;
        entry.detail = detail == null ? "" : detail;
        entry.createdMs = System.currentTimeMillis();
        openJournal.put(Long.valueOf(entry.id), entry);
        journalWrites.put(Long.valueOf(entry.id), reservation);
        final JournalEntry snapshot = entry.copy();
        if (!writer.submitReserved(reservation, new Runnable() {
            @Override
            public void run() {
                try {
                    PreparedStatement p = conn.prepareStatement(
                            "INSERT INTO gamble_journal(id,uuid,game,bet,"
                            + "payout,status,detail,created_ms)"
                            + " VALUES(?,?,?,?,?,?,?,?)");
                    p.setLong(1, snapshot.id);
                    p.setString(2, snapshot.uuid.toString());
                    p.setString(3, snapshot.game);
                    p.setLong(4, snapshot.bet);
                    p.setLong(5, snapshot.payout);
                    p.setString(6, snapshot.status);
                    p.setString(7, snapshot.detail);
                    p.setLong(8, snapshot.createdMs);
                    p.executeUpdate(); p.close();
                } catch (Exception e) {
                    warn("journalPrepare write failed: " + e);
                }
            }
        })) {
            openJournal.remove(Long.valueOf(entry.id));
            writer.release(journalWrites.remove(Long.valueOf(entry.id)));
            warn("journalPrepare insert not queued");
            return -1L;
        }
        return entry.id;
    }

    /** PREPARED -> FUNDED after the bet was deducted. */
    public synchronized boolean journalFund(long id) {
        return transition(id, ChanceMath.JOURNAL_PREPARED,
                ChanceMath.JOURNAL_FUNDED, false);
    }

    /** Set the final payout while PREPARED (jackpot pool claim). */
    public synchronized boolean journalSetPayout(final long id,
                                                 long payout) {
        JournalEntry entry = openJournal.get(Long.valueOf(id));
        if (entry == null
                || !ChanceMath.JOURNAL_PREPARED.equals(entry.status)) {
            return false;
        }
        entry.payout = Math.max(0L, payout);
        final long value = entry.payout;
        writer.submitReserved(journalWrites.get(Long.valueOf(id)),
                new Runnable() {
            @Override
            public void run() {
                try {
                    PreparedStatement p = conn.prepareStatement(
                            "UPDATE gamble_journal SET payout=?"
                            + " WHERE id=? AND status=?");
                    p.setLong(1, value);
                    p.setLong(2, id);
                    p.setString(3, ChanceMath.JOURNAL_PREPARED);
                    p.executeUpdate(); p.close();
                } catch (Exception e) {
                    warn("journalSetPayout write failed: " + e);
                }
            }
        });
        return true;
    }

    /** PREPARED -> VOID (deduction failed, or crash recovery). */
    public synchronized boolean journalVoid(long id) {
        return transition(id, ChanceMath.JOURNAL_PREPARED,
                ChanceMath.JOURNAL_VOID, true);
    }

    private boolean transition(final long id, final String from,
                               final String to, boolean terminal) {
        JournalEntry entry = openJournal.get(Long.valueOf(id));
        if (entry == null || !from.equals(entry.status)) {
            return false;
        }
        entry.status = to;
        if (terminal) openJournal.remove(Long.valueOf(id));
        BoundedWriter.Reservation reservation =
                journalWrites.get(Long.valueOf(id));
        writer.submitReserved(reservation, new Runnable() {
            @Override
            public void run() {
                try {
                    PreparedStatement p = conn.prepareStatement(
                            "UPDATE gamble_journal SET status=?"
                            + " WHERE id=? AND status=?");
                    p.setString(1, to);
                    p.setLong(2, id);
                    p.setString(3, from);
                    p.executeUpdate(); p.close();
                } catch (Exception e) {
                    warn("journal transition write failed: " + e);
                }
            }
        });
        if (terminal) {
            writer.release(journalWrites.remove(Long.valueOf(id)));
        }
        return true;
    }

    /**
     * Claim FUNDED -> SETTLED exactly once (in memory, under lock)
     * and queue the settle transaction (conditional UPDATE + stats
     * + daily). Returns the entry when this caller won the claim
     * (and must pay entry.payout), null when already settled/void
     * or missing. Stats/daily in memory update with the claim, so
     * reads never wait for the queued write.
     */
    public synchronized JournalEntry journalSettle(long id,
                                                   final int day) {
        JournalEntry entry = openJournal.get(Long.valueOf(id));
        if (entry == null || !ChanceMath.journalCanSettle(entry.status)) {
            return null;
        }
        entry.status = ChanceMath.JOURNAL_SETTLED;
        openJournal.remove(Long.valueOf(id));
        final JournalEntry settled = entry.copy();

        Map<String, Stats> byGame = statsMap(entry.uuid);
        Stats stats = byGame.get(entry.game);
        if (stats == null) {
            stats = new Stats();
            byGame.put(entry.game, stats);
        }
        stats.plays++;
        if (entry.won()) stats.wins++;
        stats.wagered += entry.bet;
        stats.returned += entry.payout;
        Map<Integer, long[]> byDay = dailyMap(entry.uuid);
        long[] daily = byDay.get(Integer.valueOf(day));
        if (daily == null) {
            daily = new long[2];
            byDay.put(Integer.valueOf(day), daily);
        }
        daily[0] += entry.bet;
        daily[1] += entry.payout;

        writer.submitReserved(journalWrites.get(Long.valueOf(id)),
                new Runnable() {
            @Override
            public void run() {
                boolean autoCommit = true;
                try {
                    autoCommit = conn.getAutoCommit();
                    conn.setAutoCommit(false);
                    PreparedStatement p = conn.prepareStatement(
                            "UPDATE gamble_journal SET status=?"
                            + " WHERE id=? AND status=?");
                    p.setString(1, ChanceMath.JOURNAL_SETTLED);
                    p.setLong(2, settled.id);
                    p.setString(3, ChanceMath.JOURNAL_FUNDED);
                    int changed = p.executeUpdate();
                    p.close();
                    if (changed != 1) {
                        // Disk disagrees with memory (e.g. an earlier
                        // queued write failed): keep stats consistent
                        // with the journal row and say so loudly.
                        conn.rollback();
                        warn("journalSettle write found no FUNDED row "
                                + settled.id + "; stats not written");
                        return;
                    }
                    upsertStats(settled);
                    upsertDaily(settled, day);
                    conn.commit();
                } catch (Exception e) {
                    warn("journalSettle write failed: " + e);
                    try { conn.rollback(); } catch (Exception ignored) { }
                } finally {
                    try { conn.setAutoCommit(autoCommit); }
                    catch (Exception ignored) { }
                }
            }
        });
        writer.release(journalWrites.remove(Long.valueOf(id)));
        return settled;
    }

    private void upsertStats(JournalEntry e) throws Exception {
        PreparedStatement p = conn.prepareStatement(
                "INSERT INTO gamble_stats(uuid,game,plays,wins,wagered,"
                + "returned) VALUES(?,?,1,?,?,?)"
                + " ON CONFLICT(uuid,game) DO UPDATE SET plays=plays+1,"
                + "wins=wins+?,wagered=wagered+?,returned=returned+?");
        p.setString(1, e.uuid.toString());
        p.setString(2, e.game);
        p.setLong(3, e.won() ? 1L : 0L);
        p.setLong(4, e.bet);
        p.setLong(5, e.payout);
        p.setLong(6, e.won() ? 1L : 0L);
        p.setLong(7, e.bet);
        p.setLong(8, e.payout);
        p.executeUpdate(); p.close();
    }

    private void upsertDaily(JournalEntry e, int day) throws Exception {
        PreparedStatement p = conn.prepareStatement(
                "INSERT INTO gamble_daily(uuid,day,wagered,returned)"
                + " VALUES(?,?,?,?)"
                + " ON CONFLICT(uuid,day) DO UPDATE SET"
                + " wagered=wagered+?,returned=returned+?");
        p.setString(1, e.uuid.toString());
        p.setInt(2, day);
        p.setLong(3, e.bet);
        p.setLong(4, e.payout);
        p.setLong(5, e.bet);
        p.setLong(6, e.payout);
        p.executeUpdate(); p.close();
    }

    /** Open journal entry copy, or null (terminal/unknown ids). */
    public synchronized JournalEntry journalEntry(long id) {
        JournalEntry entry = openJournal.get(Long.valueOf(id));
        return entry == null ? null : entry.copy();
    }

    /** Non-terminal journal rows for one player (recovery). */
    public synchronized List<JournalEntry> openJournal(UUID uuid) {
        List<JournalEntry> out = new ArrayList<JournalEntry>();
        for (JournalEntry entry : openJournal.values()) {
            if (entry.uuid.equals(uuid)) out.add(entry.copy());
        }
        sortById(out);
        return out;
    }

    /** Every non-terminal journal row (disable/shutdown settle). */
    public synchronized List<JournalEntry> openJournalAll() {
        List<JournalEntry> out = new ArrayList<JournalEntry>();
        for (JournalEntry entry : openJournal.values()) {
            out.add(entry.copy());
        }
        sortById(out);
        return out;
    }

    private static void sortById(List<JournalEntry> entries) {
        java.util.Collections.sort(entries,
                new java.util.Comparator<JournalEntry>() {
                    @Override
                    public int compare(JournalEntry a, JournalEntry b) {
                        return a.id < b.id ? -1 : (a.id == b.id ? 0 : 1);
                    }
                });
    }

    private JournalEntry readEntry(ResultSet rs) throws Exception {
        JournalEntry e = new JournalEntry();
        e.id = rs.getLong(1);
        e.uuid = UUID.fromString(rs.getString(2));
        e.game = rs.getString(3);
        e.bet = rs.getLong(4);
        e.payout = rs.getLong(5);
        e.status = rs.getString(6);
        e.detail = rs.getString(7) == null ? "" : rs.getString(7);
        e.createdMs = rs.getLong(8);
        return e;
    }

    // ---------- stats / daily ----------
    private Map<String, Stats> statsMap(UUID uuid) {
        Map<String, Stats> byGame = statsByPlayer.get(uuid);
        if (byGame == null) {
            byGame = new HashMap<String, Stats>();
            statsByPlayer.put(uuid, byGame);
        }
        return byGame;
    }

    private Map<Integer, long[]> dailyMap(UUID uuid) {
        Map<Integer, long[]> byDay = dailyByPlayer.get(uuid);
        if (byDay == null) {
            byDay = new HashMap<Integer, long[]>();
            dailyByPlayer.put(uuid, byDay);
        }
        return byDay;
    }

    /** Stats per game for one player; absent game = zero Stats. */
    public synchronized Map<String, Stats> stats(UUID uuid) {
        Map<String, Stats> out = new HashMap<String, Stats>();
        Map<String, Stats> byGame = statsByPlayer.get(uuid);
        for (String g : ChanceMath.GAMES) {
            Stats stats = byGame == null ? null : byGame.get(g);
            out.put(g, stats == null ? new Stats() : stats.copy());
        }
        return out;
    }

    /** Today's net loss: max(0, wagered - returned) for the day. */
    public synchronized long dailyWagered(UUID uuid, int day) {
        Map<Integer, long[]> byDay = dailyByPlayer.get(uuid);
        long[] daily = byDay == null ? null : byDay.get(Integer.valueOf(day));
        return daily == null ? 0L : daily[0];
    }

    public synchronized long dailyNetLoss(UUID uuid, int day) {
        Map<Integer, long[]> byDay = dailyByPlayer.get(uuid);
        long[] daily = byDay == null ? null : byDay.get(Integer.valueOf(day));
        return daily == null ? 0L : Math.max(0L, daily[0] - daily[1]);
    }

    /** Admin reset: stats + daily cleared; journal rows untouched
     *  (a funded bet still settles exactly once). */
    public synchronized void resetGambleStats(final UUID uuid) {
        statsByPlayer.remove(uuid);
        dailyByPlayer.remove(uuid);
        enqueue(new Runnable() {
            @Override
            public void run() {
                try {
                    PreparedStatement p = conn.prepareStatement(
                            "DELETE FROM gamble_stats WHERE uuid=?");
                    p.setString(1, uuid.toString());
                    p.executeUpdate(); p.close();
                    p = conn.prepareStatement(
                            "DELETE FROM gamble_daily WHERE uuid=?");
                    p.setString(1, uuid.toString());
                    p.executeUpdate(); p.close();
                } catch (Exception e) {
                    warn("resetGambleStats write failed: " + e);
                }
            }
        }, "resetGambleStats");
    }

    // ---------- session + crate daily + today totals ----------
    private Map<Integer, long[]> crateDailyMap(UUID uuid) {
        Map<Integer, long[]> byDay = crateDailyByPlayer.get(uuid);
        if (byDay == null) {
            byDay = new HashMap<Integer, long[]>();
            crateDailyByPlayer.put(uuid, byDay);
        }
        return byDay;
    }

    private Session sessionState(UUID uuid) {
        Session session = sessions.get(uuid);
        if (session == null) {
            session = new Session();
            sessions.put(uuid, session);
        }
        return session;
    }

    /** Session totals copy (zeros when nothing played yet). */
    public synchronized Session session(UUID uuid) {
        Session session = sessions.get(uuid);
        return session == null ? new Session() : session.copy();
    }

    /** Quit: the next join starts a fresh session. */
    public synchronized void endSession(UUID uuid) {
        sessions.remove(uuid);
    }

    /**
     * Record one crate open's economics: session + today's crate
     * totals (persisted). value/keyPrice are coin-equivalents at
     * roll time. Returns session plays after this open.
     */
    public synchronized long recordCrateEconomics(final UUID uuid,
                                                  final int day,
                                                  final long keyPrice,
                                                  final long value) {
        Session session = sessionState(uuid);
        session.plays++; session.cratePlays++;
        session.crateNet += value - keyPrice;
        Map<Integer, long[]> byDay = crateDailyMap(uuid);
        long[] daily = byDay.get(Integer.valueOf(day));
        if (daily == null) {
            daily = new long[3];
            byDay.put(Integer.valueOf(day), daily);
        }
        daily[0]++; daily[1] += keyPrice; daily[2] += value;
        final long plays = session.plays;
        writer.submitCoalesced("crate-daily:" + uuid + "|" + day,
                new Runnable() {
            @Override
            public void run() {
                try {
                    PreparedStatement p = conn.prepareStatement(
                            "INSERT INTO crate_daily(uuid,day,opens,"
                            + "key_value,returned) VALUES(?,?,1,?,?)"
                            + " ON CONFLICT(uuid,day) DO UPDATE SET"
                            + " opens=opens+1,"
                            + " key_value=key_value+?,"
                            + " returned=returned+?");
                    p.setString(1, uuid.toString());
                    p.setInt(2, day);
                    p.setLong(3, keyPrice);
                    p.setLong(4, value);
                    p.setLong(5, keyPrice);
                    p.setLong(6, value);
                    p.executeUpdate(); p.close();
                } catch (Exception e) {
                    warn("recordCrateEconomics write failed: " + e);
                }
            }
        });
        return plays;
    }

    /** Record one settled gamble bet in the session totals. */
    public synchronized long recordGambleSession(UUID uuid, long bet,
                                                 long payout) {
        Session session = sessionState(uuid);
        session.plays++; session.gamblePlays++;
        session.gambleNet += payout - bet;
        return session.plays;
    }

    /** Crate net today: returned value minus key prices. */
    public synchronized long crateNetToday(UUID uuid, int day) {
        Map<Integer, long[]> byDay = crateDailyByPlayer.get(uuid);
        long[] daily = byDay == null ? null
                : byDay.get(Integer.valueOf(day));
        return daily == null ? 0L : daily[2] - daily[1];
    }

    public synchronized long crateOpensToday(UUID uuid, int day) {
        Map<Integer, long[]> byDay = crateDailyByPlayer.get(uuid);
        long[] daily = byDay == null ? null
                : byDay.get(Integer.valueOf(day));
        return daily == null ? 0L : daily[0];
    }

    /** Gamble net today (signed): returned minus wagered. */
    public synchronized long gambleNetToday(UUID uuid, int day) {
        Map<Integer, long[]> byDay = dailyByPlayer.get(uuid);
        long[] daily = byDay == null ? null
                : byDay.get(Integer.valueOf(day));
        return daily == null ? 0L : daily[1] - daily[0];
    }

    /** Combined crate + gamble net today (signed). */
    public long netToday(UUID uuid, int day) {
        return crateNetToday(uuid, day) + gambleNetToday(uuid, day);
    }

    /** Total crate opens across tiers (persisted crate_state). */
    public synchronized long totalCrateOpens(UUID uuid) {
        long total = 0L;
        String prefix = uuid + "|";
        for (Map.Entry<String, CrateState> e : crateStates.entrySet()) {
            if (e.getKey().startsWith(prefix)) total += e.getValue().opens;
        }
        return total;
    }

    // ---------- jackpot pool ----------
    /** Current pool; seeds it on first read when absent. */
    public synchronized long jackpotPool(long seed) {
        if (!jackpotLoaded) {
            jackpotLoaded = true;
            jackpotPool = Math.max(0L, seed);
            queueJackpotSave();
        }
        return jackpotPool;
    }

    public synchronized void setJackpotPool(long pool) {
        jackpotLoaded = true;
        jackpotPool = Math.max(0L, pool);
        queueJackpotSave();
    }

    private void queueJackpotSave() {
        queueJackpotSave(null);
    }

    private void queueJackpotSave(BoundedWriter.Reservation reservation) {
        final long pool = jackpotPool;
        writer.submitCoalescedReserved(reservation, "jackpot",
                new Runnable() {
            @Override
            public void run() {
                try {
                    PreparedStatement p = conn.prepareStatement(
                            "INSERT INTO jackpot(id,pool) VALUES(1,?)"
                            + " ON CONFLICT(id) DO UPDATE SET pool=?");
                    p.setLong(1, pool);
                    p.setLong(2, pool);
                    p.executeUpdate(); p.close();
                } catch (Exception e) {
                    warn("setJackpotPool write failed: " + e);
                }
            }
        });
    }

    /**
     * Atomically add a bet contribution and, on a win, claim the
     * whole pool (contribution included) and reseed. Returns the
     * payout on a win, or -1 on a loss (pool kept the contribution).
     * Called once per funded jackpot bet, before the animation, so
     * the journal payout is final even if the player disconnects.
     */
    public synchronized long jackpotPlay(long seed, long contribution,
                                         boolean win) {
        return jackpotPlay(seed, contribution, win, -1L);
    }

    /**
     * As {@link #jackpotPlay(long, long, boolean)}, with the pool
     * save queued against the bet's held write reservation
     * ({@code journalId}), so a claimed pool always reseeds on
     * disk even when the queue is full of other bets.
     */
    public synchronized long jackpotPlay(long seed, long contribution,
                                         boolean win, long journalId) {
        long pool = jackpotPool(seed) + Math.max(0L, contribution);
        BoundedWriter.Reservation reservation =
                journalWrites.get(Long.valueOf(journalId));
        jackpotLoaded = true;
        jackpotPool = win ? Math.max(0L, seed) : pool;
        queueJackpotSave(reservation);
        return win ? pool : -1L;
    }

    // ---------- admin toggles (chance_meta) ----------
    /** Stored toggle override, or null when never set by an admin. */
    public synchronized Boolean metaBool(String key) {
        return meta.get(key);
    }

    public synchronized void setMetaBool(final String key,
                                         final boolean value) {
        meta.put(key, Boolean.valueOf(value));
        writer.submitCoalesced("meta:" + key, new Runnable() {
            @Override
            public void run() {
                try {
                    PreparedStatement p = conn.prepareStatement(
                            "INSERT INTO chance_meta(key,value) VALUES(?,?)"
                            + " ON CONFLICT(key) DO UPDATE SET value=?");
                    p.setString(1, key);
                    p.setString(2, value ? "true" : "false");
                    p.setString(3, value ? "true" : "false");
                    p.executeUpdate(); p.close();
                } catch (Exception e) {
                    warn("setMetaBool write failed: " + e);
                }
            }
        });
    }

    // ---------- legacy pending state ----------
    public synchronized PlayerState state(UUID uuid) {
        PlayerState out = playerStates.get(uuid);
        if (out == null) {
            out = new PlayerState();
            playerStates.put(uuid, out);
        }
        return out;
    }

    public synchronized PlayerState peekState(UUID uuid) {
        return playerStates.get(uuid);
    }

    /**
     * Queue a pending-state save (coalesced per player). Returns
     * whether it was accepted; false = queue full/closing, the
     * in-memory pending stands and the next save retries it.
     */
    public synchronized boolean saveState(final UUID uuid) {
        PlayerState state = playerStates.get(uuid);
        if (state == null) return true;
        knownPlayerRows.add(uuid);
        final String pending =
                state.cratePending == null ? "" : state.cratePending;
        boolean accepted = writer.submitCoalesced("pending:" + uuid,
                new Runnable() {
                    @Override
                    public void run() {
                        try {
                            PreparedStatement p = conn.prepareStatement(
                                    "INSERT INTO player_state"
                                    + "(uuid,crate_pending) VALUES(?,?)"
                                    + " ON CONFLICT(uuid) DO UPDATE SET"
                                    + " crate_pending=?");
                            p.setString(1, uuid.toString());
                            p.setString(2, pending);
                            p.setString(3, pending);
                            p.executeUpdate(); p.close();
                        } catch (Exception e) {
                            warn("saveState write failed: " + e);
                        }
                    }
                });
        if (!accepted) {
            warn("saveState not queued: write queue full or closing");
        }
        return accepted;
    }

    /** Name kept for callers; queued async, see {@link #saveState}. */
    public boolean saveStateSync(UUID uuid) {
        return saveState(uuid);
    }

    /**
     * One-way import from LotusShop shop.db player_state
     * (crate_pending). Only rows absent here are imported, so a
     * later restart never overwrites Chance data with stale shop.db
     * values. Imported rows apply to memory at once and queue as
     * one batch write. Returns rows imported.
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
                    "SELECT uuid,crate_pending FROM player_state");
            while (rs.next()) {
                UUID uuid = parseUuid(rs.getString(1));
                if (uuid == null || knownPlayerRows.contains(uuid)) {
                    continue;
                }
                String pending = rs.getString(2) == null ? "" : rs.getString(2);
                if (pending.isEmpty()) continue;
                PlayerState existing = playerStates.get(uuid);
                if (existing != null && existing.cratePending != null
                        && !existing.cratePending.isEmpty()) {
                    continue; // unsaved in-memory pending wins
                }
                PlayerState state = existing == null
                        ? new PlayerState() : existing;
                state.cratePending = pending;
                playerStates.put(uuid, state);
                knownPlayerRows.add(uuid);
                rows.add(new String[]{uuid.toString(), pending});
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
            enqueue(new Runnable() {
                @Override
                public void run() {
                    try {
                        for (String[] row : rows) {
                            PreparedStatement p = conn.prepareStatement(
                                    "INSERT OR IGNORE INTO player_state"
                                    + "(uuid,crate_pending) VALUES(?,?)");
                            p.setString(1, row[0]);
                            p.setString(2, row[1]);
                            p.executeUpdate(); p.close();
                        }
                    } catch (Exception e) {
                        warn("shop.db migration write failed: " + e);
                    }
                }
            }, "shop.db migration");
            if (logger != null) {
                logger.info("LotusChance migrated " + rows.size()
                        + " player row(s) from LotusShop shop.db"
                        + " (crate pending).");
            }
        }
        return rows.size();
    }

    /** Final pending snapshots, drain the writer, close the file. */
    public synchronized void close() {
        if (closed) return;
        closed = true;
        List<UUID> rejected = new ArrayList<UUID>();
        for (UUID uuid : new ArrayList<UUID>(playerStates.keySet())) {
            if (!saveState(uuid)) rejected.add(uuid);
        }
        if (!rejected.isEmpty()) {
            writer.flush(10000L);
            for (UUID uuid : rejected) saveState(uuid);
        }
        writer.close(10000L);
        try { conn.close(); }
        catch (Exception e) { warn("close failed: " + e); }
    }
}
