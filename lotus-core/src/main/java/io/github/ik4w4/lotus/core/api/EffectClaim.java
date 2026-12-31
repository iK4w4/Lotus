package io.github.ik4w4.lotus.core.api;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * One-proc-per-event coordination between Lotus modules
 * (docs/EFFECT-MATRIX.md): when two modules can proc the same
 * mechanic on the same Bukkit event - Combat crit vs Critical
 * enchant, skill extra-drop vs Fortune Soul - the first
 * successful roll claims the mechanic for that event and the
 * other module stands down, so the mechanic can never proc
 * twice on one hit/block. A failed roll claims nothing, so the
 * second module still gets its roll: the combined chance is
 * the union 1-(1-a)(1-b), never a double proc.
 *
 * Keys are the event objects themselves in a WeakHashMap, so
 * entries vanish with the event; nothing to clean up. Main
 * thread only, like the events it guards.
 */
public final class EffectClaim {

    public static final String CRIT = "crit";
    public static final String EXTRA_DROP = "extra-drop";

    private static final Map<Object, Set<String>> CLAIMS =
            Collections.synchronizedMap(
                    new WeakHashMap<Object, Set<String>>());

    private EffectClaim() { }

    /** True when this mechanic already procced on this event. */
    public static boolean isClaimed(Object event, String mechanic) {
        if (event == null || mechanic == null) return false;
        synchronized (CLAIMS) {
            Set<String> set = CLAIMS.get(event);
            return set != null && set.contains(mechanic);
        }
    }

    /**
     * Claim the mechanic for this event after a successful roll.
     * Returns false when another module already claimed it (the
     * caller must then suppress its proc).
     */
    public static boolean claim(Object event, String mechanic) {
        if (event == null || mechanic == null) return true;
        synchronized (CLAIMS) {
            Set<String> set = CLAIMS.get(event);
            if (set == null) {
                set = new HashSet<String>();
                CLAIMS.put(event, set);
            }
            return set.add(mechanic);
        }
    }
}
