package io.github.ik4w4.lotus.core.api;

import java.util.Locale;

/**
 * Server difficulty multipliers, shared by every Lotus module:
 *
 *   Difficulty d = LotusCoreApi.get().difficulty();
 *   long xp = Difficulty.scale(baseSkillXp, d.skillXp);
 *
 * skillXp / levelXp / coins scale rewards up or down; shopPrice /
 * claimCost scale costs. Every multiplier is clamped to 0.1..10 in the
 * constructor, so a bad config value can never zero out or explode a
 * reward. Immutable; LotusCore swaps the whole object live on
 * /lotus reload and /lotus difficulty.
 *
 * Preset table (difficulty.preset in LotusCore config.yml, default
 * normal; per-preset overrides and a custom preset live there too):
 *
 *   preset      skillXp  levelXp  coins  shopPrice  claimCost
 *   super-easy   2.6667      2.0    2.0       0.75        0.5
 *   easy            1.5     1.25    1.5        0.9       0.75
 *   normal          1.0      1.0    1.0        1.0        1.0
 *   hard            0.6     0.75   0.75       1.25        1.5
 *
 * One canonical curve (docs/DIFFICULTY-20261231.md): coins
 * scales coin REWARDS, shopPrice scales coin COSTS (shop,
 * perks, backpack, enchant coins, XP bottles, pets, kits),
 * claimCost scales land costs. Purchasing power vs normal:
 * super-easy 2/0.75 = 2.67x, easy 1.67x, hard 0.6x. Fairness
 * never scales: gamble/crate odds+RTP, effect strengths,
 * caps (balance/skills/level), cooldowns.
 *
 * super-easy skillXp 2.6667 turns a 3 XP log into 8 XP
 * (round(3 * 2.6667) = 8) without touching shop or claim prices.
 */
public final class Difficulty {

    /** Smallest / largest multiplier any field can hold. */
    public static final double MIN_MULTIPLIER = 0.1;
    public static final double MAX_MULTIPLIER = 10.0;

    /** All multipliers 1.0; also the fallback when none is set. */
    public static final Difficulty NORMAL =
            new Difficulty("normal", 1.0, 1.0, 1.0, 1.0, 1.0);

    /** Preset name this instance came from ("custom" when hand-built). */
    public final String preset;
    public final double skillXp;
    public final double levelXp;
    public final double coins;
    public final double shopPrice;
    public final double claimCost;

    /**
     * Every multiplier is clamped to 0.1..10; NaN becomes 1.0.
     * A null/blank preset name becomes "custom".
     */
    public Difficulty(String preset, double skillXp, double levelXp,
                      double coins, double shopPrice, double claimCost) {
        this.preset = preset == null || preset.trim().isEmpty()
                ? "custom" : preset.trim().toLowerCase(Locale.ROOT);
        this.skillXp = clamp(skillXp);
        this.levelXp = clamp(levelXp);
        this.coins = clamp(coins);
        this.shopPrice = clamp(shopPrice);
        this.claimCost = clamp(claimCost);
    }

    /**
     * The built-in preset table: "super-easy", "easy", "normal" or
     * "hard" (case-insensitive; '_' and spaces count as '-').
     * Returns null for anything else, including "custom" - custom
     * values come from config, not this table. Config overrides are
     * NOT applied here; the live effective value is
     * LotusCoreApi.get().difficulty().
     */
    public static Difficulty preset(String name) {
        String key = normalize(name);
        if (key == null) {
            return null;
        }
        if (key.equals("super-easy")) {
            return new Difficulty("super-easy", 2.6667, 2.0, 2.0, 0.75, 0.5);
        }
        if (key.equals("easy")) {
            return new Difficulty("easy", 1.5, 1.25, 1.5, 0.9, 0.75);
        }
        if (key.equals("normal")) {
            return NORMAL;
        }
        if (key.equals("hard")) {
            return new Difficulty("hard", 0.6, 0.75, 0.75, 1.25, 1.5);
        }
        return null;
    }

    /** Canonical preset name ("Super_Easy" -&gt; "super-easy"), or null. */
    public static String normalize(String name) {
        if (name == null) {
            return null;
        }
        String key = name.trim().toLowerCase(Locale.ROOT)
                .replace('_', '-').replace(' ', '-');
        return key.isEmpty() ? null : key;
    }

    /**
     * round(base * mult). A base of 0 or less is returned unchanged
     * (free stays free, a penalty stays a penalty); a positive base
     * never scales below 1.
     */
    public static long scale(long base, double mult) {
        if (base <= 0L) {
            return base;
        }
        long scaled = Math.round(base * mult);
        return scaled < 1L ? 1L : scaled;
    }

    /** "2.6667" / "1.25" / "2" - up to 4 decimals, no trailing zeros. */
    public static String format(double mult) {
        String text = String.format(Locale.ROOT, "%.4f", mult);
        if (text.indexOf('.') >= 0) {
            text = text.replaceAll("0+$", "").replaceAll("\\.$", "");
        }
        return text;
    }

    private static double clamp(double value) {
        if (Double.isNaN(value)) {
            return 1.0;
        }
        if (value < MIN_MULTIPLIER) {
            return MIN_MULTIPLIER;
        }
        if (value > MAX_MULTIPLIER) {
            return MAX_MULTIPLIER;
        }
        return value;
    }

    @Override
    public String toString() {
        return preset + " (skill XP x" + format(skillXp)
                + ", level XP x" + format(levelXp)
                + ", coins x" + format(coins)
                + ", shop price x" + format(shopPrice)
                + ", claim cost x" + format(claimCost) + ")";
    }
}
