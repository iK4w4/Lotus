package io.github.ik4w4.lotus.shop;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pure rapid-trade chat aggregator (no Bukkit): repeat buys and
 * sell-hand sales inside one sliding window merge per message key
 * + item label into ONE summary line each, instead of one chat
 * line per click. ShopService owns the flush timer
 * ({@link #WINDOW_TICKS} after the last trade); this class only
 * accumulates and drains, so the merge rules are unit-tested.
 *
 * Bulk sales (sell-all, sell GUI) are already one line and stay
 * immediate in ShopService; they flush any pending entries first
 * so chat order stays chronological.
 */
public final class TradeChatAgg {

    /** Flush delay after the last trade: 40 ticks = 2 seconds. */
    public static final long WINDOW_TICKS = 40L;

    /**
     * Most distinct key+item lines held per player. A further
     * distinct trade drains the held lines immediately (returned
     * from {@link #add}) so a long mixed spree never turns into
     * one giant delayed dump.
     */
    public static final int MAX_DISTINCT = 4;

    /** One merged summary: message key, item label, summed amounts. */
    public static final class Entry {
        public final String key;
        public final String item;
        public long amount;
        public long total;

        Entry(String key, String item) {
            this.key = key;
            this.item = item;
        }
    }

    private final Map<UUID, LinkedHashMap<String, Entry>> pending =
            new HashMap<UUID, LinkedHashMap<String, Entry>>();

    /**
     * Merge one trade. Returns entries the caller must send now
     * (the held lines, when a new distinct line would exceed
     * {@link #MAX_DISTINCT}); empty in the normal merge case.
     * Invalid input (null ids, non-positive amount/total) is
     * ignored and merges nothing.
     */
    public List<Entry> add(UUID player, String key, String item,
                           long amount, long total) {
        if (player == null || key == null || item == null
                || amount <= 0L || total < 0L) {
            return Collections.emptyList();
        }
        LinkedHashMap<String, Entry> lines = pending.get(player);
        if (lines == null) {
            lines = new LinkedHashMap<String, Entry>();
            pending.put(player, lines);
        }
        String id = key + "\0" + item;
        Entry entry = lines.get(id);
        List<Entry> flushNow = Collections.emptyList();
        if (entry == null && lines.size() >= MAX_DISTINCT) {
            flushNow = new ArrayList<Entry>(lines.values());
            lines.clear();
        }
        if (entry == null) {
            entry = new Entry(key, item);
            lines.put(id, entry);
        }
        entry.amount += amount;
        entry.total += total;
        return flushNow;
    }

    /** Remove and return the player's held lines, oldest first. */
    public List<Entry> drain(UUID player) {
        if (player == null) return Collections.emptyList();
        LinkedHashMap<String, Entry> lines = pending.remove(player);
        if (lines == null || lines.isEmpty()) {
            return Collections.emptyList();
        }
        return new ArrayList<Entry>(lines.values());
    }

    /** True when the player has held lines waiting for the timer. */
    public boolean hasPending(UUID player) {
        LinkedHashMap<String, Entry> lines =
                player == null ? null : pending.get(player);
        return lines != null && !lines.isEmpty();
    }

    /** Players with held lines (shutdown flush). */
    public List<UUID> pendingPlayers() {
        return new ArrayList<UUID>(pending.keySet());
    }
}
