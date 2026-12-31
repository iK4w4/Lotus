package io.github.ik4w4.lotus.core.economy;

import io.github.ik4w4.lotus.core.api.event.CoinsChangeEvent;
import io.github.ik4w4.lotus.core.data.BoundedWriter;
import io.github.ik4w4.lotus.core.data.Database;
import io.github.ik4w4.lotus.core.data.PlayerData;
import io.github.ik4w4.lotus.core.data.PlayerStore;
import org.bukkit.Bukkit;

import java.util.UUID;
import java.util.logging.Logger;

/**
 * Coins economy API used by every Lotus module. This is the single
 * abstraction all modules call, so the balance source can switch
 * without any module changing:
 *
 * - Default (economy.provider: lotus): balances live in LotusCore's
 *   SQLite. Every change is atomic per player, ledgered, and queued
 *   to the bounded async writer (ledger row first, then the balance
 *   snapshot) - no caller ever waits on disk for a save. When the
 *   queue is full the change is refused up front with
 *   Result.STORAGE_FULL and nothing moves.
 * - economy.provider: vault-external: an ExternalEconomy (another
 *   plugin's Vault provider, e.g. EssentialsX) holds the balances.
 *   The same methods deposit/withdraw there instead. Lotus moves
 *   whole coins only, floors the exact balance for display, still
 *   applies economy.max-balance to adds/transfers/admin set, still
 *   fires CoinsChangeEvent, and still writes its ledger (audit
 *   trail; the external balance is the source of truth). The
 *   PlayerData coin column becomes a last-seen mirror, refreshed on
 *   every read and change, so switching back to lotus resumes from
 *   the last balance Lotus saw - it is not a migration.
 *   When no external provider is available the plugin leaves the
 *   backend unset (with a WARN) and this service serves lotus
 *   balances, so a missing Vault never breaks the economy.
 *
 * Amounts are whole coins. Reasons are short machine strings, e.g.
 * "shop-buy", "quest-reward", "pay:Steve", "level-prize:12".
 *
 * A cancellable CoinsChangeEvent fires before each change is applied,
 * under the player's balance lock so its old/new values cannot go stale;
 * cancelling returns Result.CANCELLED and nothing moves. In external
 * mode the event's old/new are whole-coin floors of the exact balance.
 */
public final class EconomyService {

    private final PlayerStore store;
    private final Database database;
    private volatile long maxBalance;
    /** Non-null only while vault-external is configured AND resolved. */
    private volatile ExternalEconomy external;
    private volatile Logger logger;

    public EconomyService(PlayerStore store, Database database, long maxBalance) {
        this.store = store;
        this.database = database;
        this.maxBalance = maxBalance;
    }

    public long getMaxBalance() {
        return maxBalance;
    }

    /** Live reload hook (config economy.max-balance). */
    public void setMaxBalance(long maxBalance) {
        this.maxBalance = maxBalance;
    }

    /** Plugin logger for external-provider failure lines. */
    public void setLogger(Logger logger) {
        this.logger = logger;
    }

    /**
     * Switch the balance source. Null = lotus balances (the default
     * and the fallback). Called by the plugin at enable, on reload,
     * and once shortly after startup when an external provider
     * registers late; safe to call live, in-flight operations finish
     * on the backend they started with.
     */
    public void setExternalEconomy(ExternalEconomy external) {
        this.external = external;
    }

    /** True while balances come from the external Vault provider. */
    public boolean isExternalActive() {
        return external != null;
    }

    /** External provider name while active, else null. */
    public String externalName() {
        ExternalEconomy backend = external;
        if (backend == null) {
            return null;
        }
        try {
            return backend.name();
        } catch (RuntimeException e) {
            return "external Vault provider";
        }
    }

    public long getBalance(UUID uuid) {
        PlayerData data = store.get(uuid);
        if (data == null) {
            return 0L;
        }
        ExternalEconomy backend = external;
        if (backend == null) {
            return data.getCoins();
        }
        long whole = CoinMath.wholeCoins(safeBalance(backend, uuid));
        if (whole < 0L) {
            // Provider read failed: last-seen mirror beats a fake 0.
            return data.getCoins();
        }
        mirror(data, whole);
        return whole;
    }

    public boolean has(UUID uuid, long amount) {
        if (amount < 0L) {
            return false;
        }
        ExternalEconomy backend = external;
        if (backend == null || store.get(uuid) == null) {
            return getBalance(uuid) >= amount;
        }
        double exact = safeBalance(backend, uuid);
        // Exact check: 100.5 has 100, not 101. A failed read has
        // nothing, so charges stop instead of guessing.
        return CoinMath.wholeCoins(exact) >= 0L && exact >= (double) amount;
    }

    /**
     * Name kept for callers; no longer synchronous. Identical to
     * {@link #addCoins}: the balance moves in memory at once and
     * the ledger + snapshot queue on the bounded async writer, so
     * the caller (usually the main thread) never waits on disk.
     * Queue order plus the disable drain provide durability; a
     * crash in the short async window can lose the last payout
     * together with the claim that paid it, never duplicate it.
     * In external mode the deposit itself is synchronous (the
     * provider owns durability), as before.
     */
    public CoinMath.Result addCoinsSync(UUID uuid, long amount,
                                        String reason) {
        return addCoins(uuid, amount, reason);
    }

    /** True when the ledger recorded a charge with this reason. */
    public boolean hasLedgerDebit(UUID uuid, String reason) {
        return database != null && database.hasLedgerDebit(uuid, reason);
    }

    /**
     * Add coins, clamped to economy.max-balance (and to the long
     * ceiling): a prize/gamble/sell payout that would pass the cap
     * lands partially instead of failing or overflowing. Returns
     * OK when any coins landed; OVER_MAX when the balance is
     * already at/over the cap and nothing could land (the existing
     * balance is never wiped down by an add). Callers that report
     * an exact paid amount compare the balance before/after.
     */
    public CoinMath.Result addCoins(UUID uuid, long amount, String reason) {
        PlayerData data = store.get(uuid);
        if (data == null || amount <= 0L) {
            return CoinMath.Result.INVALID_AMOUNT;
        }
        BoundedWriter.Reservation reservation = reserveWrites(2);
        if (reservation == null && database != null) {
            return CoinMath.Result.STORAGE_FULL;
        }
        try {
            return addCoinsReserved(data, uuid, amount, reason,
                    reservation);
        } finally {
            releaseWrites(reservation);
        }
    }

    private CoinMath.Result addCoinsReserved(PlayerData data, UUID uuid,
            long amount, String reason,
            BoundedWriter.Reservation reservation) {
        ExternalEconomy backend = external;
        synchronized (data) {
            if (backend != null) {
                return addExternal(backend, data, uuid, amount, reason,
                        reservation);
            }
            long added = CoinMath.clampedAddAmount(
                    data.getCoins(), amount, maxBalance);
            if (added <= 0L) {
                return CoinMath.Result.OVER_MAX;
            }
            long after = data.getCoins() + added;
            if (fireCancelled(uuid, data.getCoins(), after, reason)) {
                return CoinMath.Result.CANCELLED;
            }
            data.setCoins(after);
            if (database != null) database.logTransactionAsync(uuid, added, after, reason, reservation);
            if (database != null) database.savePlayerAsync(data, reservation);
            return CoinMath.Result.OK;
        }
    }

    /** Caller holds the player's lock. */
    private CoinMath.Result addExternal(ExternalEconomy backend,
                                        PlayerData data, UUID uuid,
                                        long amount, String reason,
                                        BoundedWriter.Reservation reservation) {
        if (!safeEnsure(backend, data)) {
            return CoinMath.Result.EXTERNAL_FAILURE;
        }
        double exact = safeBalance(backend, uuid);
        long before = CoinMath.wholeCoins(exact);
        if (before < 0L) {
            return CoinMath.Result.EXTERNAL_FAILURE;
        }
        long added = CoinMath.clampedAddAmountExact(exact, amount, maxBalance);
        if (added <= 0L) {
            mirror(data, before);
            return CoinMath.Result.OVER_MAX;
        }
        if (fireCancelled(uuid, before, before + added, reason)) {
            return CoinMath.Result.CANCELLED;
        }
        if (!safeDeposit(backend, uuid, (double) added)) {
            warn("deposit of " + added + " to " + uuid + " (" + reason
                    + ") was refused by " + externalName());
            return CoinMath.Result.EXTERNAL_FAILURE;
        }
        long after = wholeAfter(backend, uuid, before + added);
        mirror(data, after);
        if (database != null) database.logTransactionAsync(uuid, added, after, reason, reservation);
        return CoinMath.Result.OK;
    }

    /** Remove coins. INSUFFICIENT leaves the balance untouched. */
    public CoinMath.Result removeCoins(UUID uuid, long amount, String reason) {
        PlayerData data = store.get(uuid);
        if (data == null) {
            return CoinMath.Result.INVALID_AMOUNT;
        }
        BoundedWriter.Reservation reservation = reserveWrites(2);
        if (reservation == null && database != null) {
            return CoinMath.Result.STORAGE_FULL;
        }
        try {
            return removeCoinsReserved(data, uuid, amount, reason,
                    reservation);
        } finally {
            releaseWrites(reservation);
        }
    }

    private CoinMath.Result removeCoinsReserved(PlayerData data, UUID uuid,
            long amount, String reason,
            BoundedWriter.Reservation reservation) {
        ExternalEconomy backend = external;
        synchronized (data) {
            if (backend != null) {
                return removeExternal(backend, data, uuid, amount, reason,
                        reservation);
            }
            CoinMath.Result check = CoinMath.checkRemove(data.getCoins(), amount);
            if (check != CoinMath.Result.OK) {
                return check;
            }
            long after = data.getCoins() - amount;
            if (fireCancelled(uuid, data.getCoins(), after, reason)) {
                return CoinMath.Result.CANCELLED;
            }
            data.setCoins(after);
            // Ledger first, then the balance snapshot, both queued:
            // order is preserved without stalling the caller on
            // disk. A crash in the async window loses charge and
            // goods-claim together (both ride bounded queues that
            // drain on disable), it does not refund one side only
            // in-session - the in-memory balance already moved.
            if (database != null) database.logTransactionAsync(uuid, -amount, after, reason, reservation);
            if (database != null) database.savePlayerAsync(data, reservation);
            return CoinMath.Result.OK;
        }
    }

    /** Caller holds the player's lock. */
    private CoinMath.Result removeExternal(ExternalEconomy backend,
                                           PlayerData data, UUID uuid,
                                           long amount, String reason,
                                           BoundedWriter.Reservation reservation) {
        if (amount <= 0L) {
            return CoinMath.Result.INVALID_AMOUNT;
        }
        double exact = safeBalance(backend, uuid);
        long before = CoinMath.wholeCoins(exact);
        if (before < 0L) {
            return CoinMath.Result.EXTERNAL_FAILURE;
        }
        if (exact < (double) amount) {
            mirror(data, before);
            return CoinMath.Result.INSUFFICIENT;
        }
        if (fireCancelled(uuid, before, before - amount, reason)) {
            return CoinMath.Result.CANCELLED;
        }
        if (!safeWithdraw(backend, uuid, (double) amount)) {
            // Lost a race with an outside change, or the provider
            // refused: re-read so the caller hears the right reason.
            double now = safeBalance(backend, uuid);
            if (CoinMath.wholeCoins(now) >= 0L && now < (double) amount) {
                mirror(data, CoinMath.wholeCoins(now));
                return CoinMath.Result.INSUFFICIENT;
            }
            warn("withdraw of " + amount + " from " + uuid + " (" + reason
                    + ") was refused by " + externalName());
            return CoinMath.Result.EXTERNAL_FAILURE;
        }
        long after = wholeAfter(backend, uuid, before - amount);
        mirror(data, after);
        if (database != null) database.logTransactionAsync(uuid, -amount, after, reason, reservation);
        return CoinMath.Result.OK;
    }

    /**
     * Set a balance (admin), clamped to economy.max-balance so an
     * admin set can never create an over-cap/overflow purse. The
     * command layer warns when the requested amount was clamped.
     * Ledgered as the delta. In external mode the exact balance is
     * set to the target, fractional remainder included.
     */
    public CoinMath.Result setCoins(UUID uuid, long amount, String reason) {
        PlayerData data = store.get(uuid);
        if (data == null || amount < 0L) {
            return CoinMath.Result.INVALID_AMOUNT;
        }
        BoundedWriter.Reservation reservation = reserveWrites(2);
        if (reservation == null && database != null) {
            return CoinMath.Result.STORAGE_FULL;
        }
        try {
            return setCoinsReserved(data, uuid, amount, reason,
                    reservation);
        } finally {
            releaseWrites(reservation);
        }
    }

    private CoinMath.Result setCoinsReserved(PlayerData data, UUID uuid,
            long amount, String reason,
            BoundedWriter.Reservation reservation) {
        ExternalEconomy backend = external;
        synchronized (data) {
            long clamped = CoinMath.clampedSetAmount(amount, maxBalance);
            if (backend != null) {
                return setExternal(backend, data, uuid, clamped, reason,
                        reservation);
            }
            if (fireCancelled(uuid, data.getCoins(), clamped, reason)) {
                return CoinMath.Result.CANCELLED;
            }
            long delta = clamped - data.getCoins();
            data.setCoins(clamped);
            if (database != null) database.logTransactionAsync(uuid, delta, clamped, reason, reservation);
            if (database != null) database.savePlayerAsync(data, reservation);
            return CoinMath.Result.OK;
        }
    }

    /** Caller holds the player's lock. */
    private CoinMath.Result setExternal(ExternalEconomy backend,
                                        PlayerData data, UUID uuid,
                                        long clamped, String reason,
                                        BoundedWriter.Reservation reservation) {
        if (!safeEnsure(backend, data)) {
            return CoinMath.Result.EXTERNAL_FAILURE;
        }
        double exact = safeBalance(backend, uuid);
        long before = CoinMath.wholeCoins(exact);
        if (before < 0L) {
            return CoinMath.Result.EXTERNAL_FAILURE;
        }
        if (fireCancelled(uuid, before, clamped, reason)) {
            return CoinMath.Result.CANCELLED;
        }
        double delta = (double) clamped - exact;
        boolean landed = delta == 0.0
                || (delta > 0.0
                        ? safeDeposit(backend, uuid, delta)
                        : safeWithdraw(backend, uuid, -delta));
        if (!landed) {
            warn("set to " + clamped + " for " + uuid + " (" + reason
                    + ") was refused by " + externalName());
            return CoinMath.Result.EXTERNAL_FAILURE;
        }
        mirror(data, clamped);
        if (database != null) {
            database.logTransactionAsync(uuid, clamped - before, clamped, reason, reservation);
        }
        return CoinMath.Result.OK;
    }

    /**
     * Atomic player-to-player transfer. Both balances change or neither does.
     * Locks in UUID order so concurrent opposite payments cannot deadlock.
     * In external mode Vault has no transaction spanning two accounts,
     * so the sender is withdrawn first and refunded in full when the
     * receiver deposit fails; only a failed refund (logged SEVERE)
     * can leave the transfer half-applied.
     */
    public CoinMath.Result transfer(UUID from, UUID to, long amount, String reason) {
        return transfer(from, to, amount, 0L, reason);
    }

    /**
     * Transfer with tax burned: sender loses amount, receiver gains
     * amount - tax, the tax leaves circulation (ledgered on both sides
     * with the same reason; the sender's ledger delta is the full amount).
     * Tax must satisfy 0 &lt;= tax &lt; amount. Both CoinsChangeEvents fire
     * before either balance moves; cancelling either aborts both.
     */
    public CoinMath.Result transfer(UUID from, UUID to, long amount, long tax, String reason) {
        if (from == null || to == null || from.equals(to)
                || tax < 0L || tax >= Math.max(1L, amount)) {
            return CoinMath.Result.INVALID_AMOUNT;
        }
        PlayerData fromData = store.get(from);
        PlayerData toData = store.get(to);
        if (fromData == null || toData == null) {
            return CoinMath.Result.INVALID_AMOUNT;
        }
        BoundedWriter.Reservation reservation = reserveWrites(4);
        if (reservation == null && database != null) {
            return CoinMath.Result.STORAGE_FULL;
        }
        try {
            return transferReserved(from, to, amount, tax, reason,
                    fromData, toData, reservation);
        } finally {
            releaseWrites(reservation);
        }
    }

    private CoinMath.Result transferReserved(UUID from, UUID to,
            long amount, long tax, String reason,
            PlayerData fromData, PlayerData toData,
            BoundedWriter.Reservation reservation) {
        ExternalEconomy backend = external;
        PlayerData first = from.compareTo(to) < 0 ? fromData : toData;
        PlayerData second = first == fromData ? toData : fromData;
        synchronized (first) {
            synchronized (second) {
                if (backend != null) {
                    return transferExternal(backend, fromData, toData,
                            from, to, amount, tax, reason, reservation);
                }
                CoinMath.Result removeCheck = CoinMath.checkRemove(fromData.getCoins(), amount);
                if (removeCheck != CoinMath.Result.OK) {
                    return removeCheck;
                }
                long received = amount - tax;
                CoinMath.Result addCheck = CoinMath.checkAdd(toData.getCoins(), received, maxBalance);
                if (addCheck != CoinMath.Result.OK) {
                    return addCheck;
                }
                long fromAfter = fromData.getCoins() - amount;
                long toAfter = toData.getCoins() + received;
                // Fire both before applying either: either cancel aborts both.
                CoinsChangeEvent fromEvent =
                        new CoinsChangeEvent(from, fromData.getCoins(), fromAfter, reason);
                CoinsChangeEvent toEvent =
                        new CoinsChangeEvent(to, toData.getCoins(), toAfter, reason);
                fire(fromEvent);
                fire(toEvent);
                if (fromEvent.isCancelled() || toEvent.isCancelled()) {
                    return CoinMath.Result.CANCELLED;
                }
                fromData.setCoins(fromAfter);
                toData.setCoins(toAfter);
                if (database != null) database.logTransactionAsync(from, -amount, fromAfter, reason, reservation);
                if (database != null) database.logTransactionAsync(to, received, toAfter, reason, reservation);
                if (database != null) database.savePlayerAsync(fromData, reservation);
                if (database != null) database.savePlayerAsync(toData, reservation);
                return CoinMath.Result.OK;
            }
        }
    }

    /** Caller holds both players' locks, in UUID order. */
    private CoinMath.Result transferExternal(ExternalEconomy backend,
                                             PlayerData fromData,
                                             PlayerData toData,
                                             UUID from, UUID to,
                                             long amount, long tax,
                                             String reason,
                                             BoundedWriter.Reservation reservation) {
        if (!safeEnsure(backend, toData)) {
            return CoinMath.Result.EXTERNAL_FAILURE;
        }
        double fromExact = safeBalance(backend, from);
        double toExact = safeBalance(backend, to);
        long fromBefore = CoinMath.wholeCoins(fromExact);
        long toBefore = CoinMath.wholeCoins(toExact);
        if (fromBefore < 0L || toBefore < 0L) {
            return CoinMath.Result.EXTERNAL_FAILURE;
        }
        if (fromExact < (double) amount) {
            mirror(fromData, fromBefore);
            return CoinMath.Result.INSUFFICIENT;
        }
        long received = amount - tax;
        if (maxBalance > 0L
                && toExact + (double) received > (double) maxBalance) {
            mirror(toData, toBefore);
            return CoinMath.Result.OVER_MAX;
        }
        CoinsChangeEvent fromEvent = new CoinsChangeEvent(
                from, fromBefore, fromBefore - amount, reason);
        CoinsChangeEvent toEvent = new CoinsChangeEvent(
                to, toBefore, toBefore + received, reason);
        fire(fromEvent);
        fire(toEvent);
        if (fromEvent.isCancelled() || toEvent.isCancelled()) {
            return CoinMath.Result.CANCELLED;
        }
        if (!safeWithdraw(backend, from, (double) amount)) {
            double now = safeBalance(backend, from);
            if (CoinMath.wholeCoins(now) >= 0L && now < (double) amount) {
                mirror(fromData, CoinMath.wholeCoins(now));
                return CoinMath.Result.INSUFFICIENT;
            }
            warn("transfer withdraw of " + amount + " from " + from
                    + " (" + reason + ") was refused by " + externalName());
            return CoinMath.Result.EXTERNAL_FAILURE;
        }
        if (!safeDeposit(backend, to, (double) received)) {
            if (safeDeposit(backend, from, (double) amount)) {
                warn("transfer deposit of " + received + " to " + to
                        + " (" + reason + ") failed; sender " + from
                        + " refunded in full.");
            } else {
                severe("transfer deposit of " + received + " to " + to
                        + " (" + reason + ") failed AND the refund of "
                        + amount + " to sender " + from + " failed. "
                        + "Restore the sender manually (e.g. /lotus eco "
                        + "give) - the coins left the sender and never "
                        + "reached the receiver.");
            }
            mirror(fromData, wholeAfter(backend, from, fromBefore));
            return CoinMath.Result.EXTERNAL_FAILURE;
        }
        long fromAfter = wholeAfter(backend, from, fromBefore - amount);
        long toAfter = wholeAfter(backend, to, toBefore + received);
        mirror(fromData, fromAfter);
        mirror(toData, toAfter);
        if (database != null) database.logTransactionAsync(from, -amount, fromAfter, reason, reservation);
        if (database != null) database.logTransactionAsync(to, received, toAfter, reason, reservation);
        return CoinMath.Result.OK;
    }

    /**
     * Fail-closed backpressure: hold capacity for this operation's
     * ledger + snapshot writes before any balance (or external
     * provider) moves. Null with a database present = queue full,
     * refuse with STORAGE_FULL; reserved writes are then never
     * refused mid-operation. Null database (tests) = no storage,
     * no reservation needed.
     */
    private BoundedWriter.Reservation reserveWrites(int writes) {
        return database == null ? null : database.reserveWrites(writes);
    }

    private void releaseWrites(BoundedWriter.Reservation reservation) {
        if (database != null) database.releaseWrites(reservation);
    }

    // ---- external backend guards: a throwing provider is a
    // failure result, never a crashed caller or a half-applied op ----

    private double safeBalance(ExternalEconomy backend, UUID uuid) {
        try {
            return backend.balance(uuid);
        } catch (RuntimeException e) {
            warn("balance read for " + uuid + " failed in "
                    + externalName() + ": " + e);
            return Double.NaN;
        }
    }

    private boolean safeEnsure(ExternalEconomy backend, PlayerData data) {
        try {
            return backend.ensureAccount(data.getUuid(), data.getName());
        } catch (RuntimeException e) {
            warn("account check for " + data.getUuid() + " failed in "
                    + externalName() + ": " + e);
            return false;
        }
    }

    private boolean safeDeposit(ExternalEconomy backend, UUID uuid,
                                double amount) {
        try {
            return backend.deposit(uuid, amount);
        } catch (RuntimeException e) {
            warn("deposit of " + amount + " to " + uuid + " threw in "
                    + externalName() + ": " + e);
            return false;
        }
    }

    private boolean safeWithdraw(ExternalEconomy backend, UUID uuid,
                                 double amount) {
        try {
            return backend.withdraw(uuid, amount);
        } catch (RuntimeException e) {
            warn("withdraw of " + amount + " from " + uuid + " threw in "
                    + externalName() + ": " + e);
            return false;
        }
    }

    /** Whole balance after a landed change; expected when unreadable. */
    private long wholeAfter(ExternalEconomy backend, UUID uuid,
                            long expected) {
        long whole = CoinMath.wholeCoins(safeBalance(backend, uuid));
        return whole < 0L ? Math.max(0L, expected) : whole;
    }

    /** Keep the Lotus-side column at the last external balance seen. */
    private static void mirror(PlayerData data, long whole) {
        if (data.getCoins() != whole) {
            data.setCoins(whole);
        }
    }

    private void warn(String message) {
        Logger log = logger;
        if (log != null) {
            log.warning("External economy: " + message);
        }
    }

    private void severe(String message) {
        Logger log = logger;
        if (log != null) {
            log.severe("External economy: " + message);
        }
    }

    private boolean fireCancelled(UUID uuid, long oldCoins, long newCoins, String reason) {
        CoinsChangeEvent event = new CoinsChangeEvent(uuid, oldCoins, newCoins, reason);
        fire(event);
        return event.isCancelled();
    }

    private static void fire(CoinsChangeEvent event) {
        try {
            Bukkit.getPluginManager().callEvent(event);
        } catch (RuntimeException e) {
            // No server (unit context) or a listener blew up mid-dispatch:
            // the economy must not corrupt or half-apply because of it.
            // Bukkit already logs listener exceptions itself; a missing
            // server means there are no listeners to honour.
        }
    }
}
