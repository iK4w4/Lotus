package io.github.ik4w4.lotus.core.economy;

/**
 * Pure coin arithmetic. No Bukkit imports: unit-testable, identical both tiers.
 * All balances are whole coins in a long. Negative balances never exist.
 */
public final class CoinMath {

    public enum Result {
        OK,
        INVALID_AMOUNT,
        INSUFFICIENT,
        OVERFLOW,
        OVER_MAX,
        /** A CoinsChangeEvent listener cancelled the change; nothing moved. */
        CANCELLED,
        /**
         * economy.provider is vault-external and the external Vault
         * provider refused or failed the operation. Nothing moved,
         * except a transfer whose deposit failed after the withdraw
         * landed and whose refund also failed - that case is logged
         * SEVERE with both UUIDs and the amount.
         */
        EXTERNAL_FAILURE,
        /**
         * The bounded async write queue is full (disk far behind):
         * refused before anything moved, rather than stalling the
         * caller on disk or queueing without bound. Retry shortly.
         */
        STORAGE_FULL
    }

    /**
     * Shipped economy.max-balance default: 100T Coins
     * (100,000,000,000,000). 0 in config = no cap. 100T is far
     * inside long range and below 2^53, so the external-economy
     * double room math stays exact at the cap; the sidebar
     * compact form reads exactly "100T".
     */
    public static final long DEFAULT_MAX_BALANCE = 100000000000000L;

    private CoinMath() {
    }

    /** Parse a player-typed amount. Returns -1 when invalid. */
    public static long parseAmount(String text) {
        if (text == null) {
            return -1L;
        }
        String trimmed = text.trim();
        if (trimmed.isEmpty() || trimmed.length() > 18) {
            return -1L;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c < '0' || c > '9') {
                return -1L;
            }
        }
        try {
            long value = Long.parseLong(trimmed);
            return value > 0L ? value : -1L;
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    public static Result checkAdd(long balance, long amount, long maxBalance) {
        if (amount <= 0L) {
            return Result.INVALID_AMOUNT;
        }
        if (balance > Long.MAX_VALUE - amount) {
            return Result.OVERFLOW;
        }
        if (maxBalance > 0L && balance + amount > maxBalance) {
            return Result.OVER_MAX;
        }
        return Result.OK;
    }

    public static Result checkRemove(long balance, long amount) {
        if (amount <= 0L) {
            return Result.INVALID_AMOUNT;
        }
        if (amount > balance) {
            return Result.INSUFFICIENT;
        }
        return Result.OK;
    }

    /**
     * How much of an add actually lands under the cap, overflow-safe.
     * Balance already at/over the cap (e.g. an old admin-given
     * balance above a newly lowered cap) adds 0 and is never wiped
     * down by an add. maxBalance <= 0 means no cap, only the long
     * overflow ceiling applies.
     */
    public static long clampedAddAmount(long balance, long amount,
                                        long maxBalance) {
        if (amount <= 0L) return 0L;
        long room;
        if (maxBalance > 0L) {
            if (balance >= maxBalance) return 0L;
            // balance < maxBalance here; a (never-valid) negative
            // balance must not make room overflow past the cap.
            room = balance < 0L ? maxBalance : maxBalance - balance;
        } else {
            room = balance < 0L ? Long.MAX_VALUE
                    : Long.MAX_VALUE - balance;
        }
        return Math.min(amount, room);
    }

    /**
     * Whole coins in an external (Vault) balance: floored, so Lotus
     * never displays or spends a fraction it does not have
     * (100.9 -> 100). NaN, infinite and negative balances are a
     * provider failure and read as -1; huge balances clamp to
     * Long.MAX_VALUE instead of overflowing.
     */
    public static long wholeCoins(double balance) {
        if (Double.isNaN(balance) || Double.isInfinite(balance)
                || balance < 0.0) {
            return -1L;
        }
        if (balance >= (double) Long.MAX_VALUE) {
            return Long.MAX_VALUE;
        }
        return (long) Math.floor(balance);
    }

    /**
     * clampedAddAmount against an exact external balance: the room
     * under the cap is floored, so a deposit never pushes the exact
     * balance past the cap (balance 99.5, cap 100, add 10 -> 0).
     * A failed balance read (wholeCoins = -1) adds 0.
     */
    public static long clampedAddAmountExact(double balance, long amount,
                                             long maxBalance) {
        if (amount <= 0L || wholeCoins(balance) < 0L) return 0L;
        if (maxBalance <= 0L) {
            long whole = wholeCoins(balance);
            long room = Long.MAX_VALUE - whole;
            return Math.min(amount, room);
        }
        double room = (double) maxBalance - balance;
        if (room < 1.0) return 0L;
        return Math.min(amount, (long) Math.floor(room));
    }

    /** Admin set amount clamped to the cap (never below 0). */
    public static long clampedSetAmount(long amount, long maxBalance) {
        if (amount <= 0L) return 0L;
        return maxBalance > 0L ? Math.min(amount, maxBalance) : amount;
    }

    public static Result checkSet(long amount, long maxBalance) {
        if (amount < 0L) {
            return Result.INVALID_AMOUNT;
        }
        if (maxBalance > 0L && amount > maxBalance) {
            return Result.OVER_MAX;
        }
        return Result.OK;
    }

    /**
     * Pay tax in whole coins: floor(amount * basisPoints / 10000).
     * basisPoints is percent*100 (500 = 5%), validated to 0..9000 by
     * config. Split division keeps huge amounts overflow-free.
     */
    public static long taxFor(long amount, int basisPoints) {
        if (amount <= 0L || basisPoints <= 0) {
            return 0L;
        }
        long bp = Math.min(basisPoints, 10000);
        return (amount / 10000L) * bp + (amount % 10000L) * bp / 10000L;
    }

    /** "1,234,567" grouping, locale-independent. */
    public static String format(long amount) {
        boolean negative = amount < 0L;
        // String form, not -amount: negating Long.MIN_VALUE overflows.
        String digits = Long.toString(amount);
        if (negative) {
            digits = digits.substring(1);
        }
        StringBuilder out = new StringBuilder();
        if (negative) {
            out.append('-');
        }
        int first = digits.length() % 3;
        if (first > 0) {
            out.append(digits, 0, first);
        }
        for (int i = first; i < digits.length(); i += 3) {
            if (i > 0) {
                out.append(',');
            }
            out.append(digits, i, i + 3);
        }
        return out.toString();
    }

    /**
     * Sidebar-compact form: exact grouped below 1,000,000, then
     * floored to 2 decimals with an M/B/T/Q suffix so a huge purse
     * fits the sidebar and never reads higher than it is:
     * 999,999 -> "999,999", 1,500,000 -> "1.5M",
     * 4,999,997,304,129 -> "4.99T", and the 100T balance cap
     * 100,000,000,000,000 -> "100T". Exact value stays in
     * /lotus balance and GUI lore (format()).
     */
    public static String formatCompact(long amount) {
        long abs = amount < 0L ? -amount : amount;
        if (abs < 1000000L || amount == Long.MIN_VALUE) {
            return format(amount);
        }
        String[] suffix = {"M", "B", "T", "Q"};
        long unit = 1000000L;
        int i = 0;
        while (i < suffix.length - 1 && abs >= unit * 1000L) {
            unit *= 1000L;
            i++;
        }
        long whole = abs / unit;
        long frac = (abs % unit) * 100L / unit; // floor: never overstate
        StringBuilder out = new StringBuilder();
        if (amount < 0L) out.append('-');
        out.append(whole);
        if (frac > 0L) {
            out.append('.');
            if (frac < 10L) out.append('0');
            out.append(frac);
            while (out.charAt(out.length() - 1) == '0') {
                out.deleteCharAt(out.length() - 1);
            }
        }
        return out.append(suffix[i]).toString();
    }
}
