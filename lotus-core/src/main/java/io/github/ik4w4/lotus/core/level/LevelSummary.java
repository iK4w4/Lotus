package io.github.ik4w4.lotus.core.level;

import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.core.util.Messages;
import io.github.ik4w4.lotus.core.util.Text;

import java.util.ArrayList;
import java.util.List;

/**
 * Readable SkyBlock-style summary of one level grant (natural
 * multi-level, admin add and admin set all share it):
 * header LvX -&gt; LvY, total Coins paid, per-level prize lines when
 * at most {@link #MAX_DETAIL_LINES} levels were paid, otherwise
 * grouped ranges (still at most that many lines, exact sums), then
 * shop-discount change and Telekinesis unlock when crossed. Prize
 * lines are difficulty-scaled per level (result.coinsMultiplier),
 * milestone bonuses included in the level prize; discount +
 * Telekinesis are the non-coin lines.
 *
 * Pure structure ({@link #entries}) is unit-tested for exact sums;
 * {@link #render} only fills messages.yml templates.
 */
public final class LevelSummary {

    /** Per-level lines up to this many paid levels, grouped above. */
    public static final int MAX_DETAIL_LINES = 10;

    /** One detail line: a single level (from == to) or a range. */
    public static final class Entry {
        public final int fromLevel;
        public final int toLevel;
        public final long prizeCoins;

        Entry(int fromLevel, int toLevel, long prizeCoins) {
            this.fromLevel = fromLevel;
            this.toLevel = toLevel;
            this.prizeCoins = prizeCoins;
        }

        public boolean grouped() {
            return toLevel > fromLevel;
        }
    }

    private LevelSummary() { }

    /**
     * Detail entries for paid levels [firstPaid, lastPaid] under
     * {@code curve}. Empty when nothing was paid (firstPaid &lt;= 0 or
     * lastPaid &lt; firstPaid). Entry prizes always sum to the exact
     * table total for the range.
     */
    public static List<Entry> entries(int firstPaid, int lastPaid,
                                      LevelCurve curve) {
        return entries(firstPaid, lastPaid, curve, 1.0);
    }

    /** Entries scaled per level by a difficulty coins multiplier. */
    public static List<Entry> entries(int firstPaid, int lastPaid,
                                      LevelCurve curve,
                                      double coinsMultiplier) {
        List<Entry> out = new ArrayList<Entry>();
        if (curve == null || firstPaid <= 0 || lastPaid < firstPaid) {
            return out;
        }
        int count = lastPaid - firstPaid + 1;
        int chunk = count <= MAX_DETAIL_LINES ? 1
                : (count + MAX_DETAIL_LINES - 1) / MAX_DETAIL_LINES;
        for (int from = firstPaid; from <= lastPaid; from += chunk) {
            int to = Math.min(lastPaid, from + chunk - 1);
            long sum = 0L;
            for (int level = from; level <= to; level++) {
                sum += curve.scaledPrizeCoinsForLevel(level, coinsMultiplier);
            }
            out.add(new Entry(from, to, sum));
        }
        return out;
    }

    /** Exact table total for paid levels [firstPaid, lastPaid]. */
    public static long tableTotal(int firstPaid, int lastPaid,
                                  LevelCurve curve) {
        long sum = 0L;
        for (Entry entry : entries(firstPaid, lastPaid, curve)) {
            sum += entry.prizeCoins;
        }
        return sum;
    }

    /**
     * Render the summary lines (colourised by Messages) for one grant
     * result. {@code header} false skips the LvX -&gt; LvY line (admin
     * output already names the player and levels).
     */
    public static List<String> render(Messages messages,
                                      LevelService.LevelUpResult result,
                                      String currency, LevelCurve curve,
                                      boolean header) {
        List<String> lines = new ArrayList<String>();
        if (header) {
            lines.add(messages.get("levelup-summary-header",
                    "old", Integer.toString(result.oldLevel),
                    "level", Integer.toString(result.newLevel)));
        }
        lines.add(messages.get("levelup-summary-total",
                "prize", CoinMath.format(result.prizeCoins),
                "currency", currency));
        if (result.prizeCoins < result.prizeTableCoins) {
            lines.add(messages.get("levelup-summary-capped",
                    "prize", CoinMath.format(result.prizeTableCoins),
                    "currency", currency));
        }
        if (result.firstPaidLevel <= 0 && result.newLevel > result.oldLevel) {
            lines.add(messages.get("levelup-summary-already-claimed"));
        }
        for (Entry entry : entries(result.firstPaidLevel,
                result.lastPaidLevel, curve, result.coinsMultiplier)) {
            if (entry.grouped()) {
                lines.add(messages.get("levelup-summary-group",
                        "from", Integer.toString(entry.fromLevel),
                        "to", Integer.toString(entry.toLevel),
                        "prize", CoinMath.format(entry.prizeCoins),
                        "currency", currency));
            } else {
                lines.add(messages.get("levelup-summary-level",
                        "level", Integer.toString(entry.fromLevel),
                        "prize", CoinMath.format(entry.prizeCoins),
                        "currency", currency));
            }
        }
        if (result.discountAfter > result.discountBefore) {
            lines.add(messages.get("levelup-summary-discount",
                    "old_discount", Text.trimDecimal(result.discountBefore),
                    "discount", Text.trimDecimal(result.discountAfter)));
        }
        if (result.telekinesisUnlocked) {
            lines.add(messages.get("levelup-summary-telekinesis"));
        }
        return lines;
    }
}
