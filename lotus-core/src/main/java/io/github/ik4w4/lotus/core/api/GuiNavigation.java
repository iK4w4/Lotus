package io.github.ik4w4.lotus.core.api;

import org.bukkit.entity.Player;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One navigation frame for every Lotus GUI (docs/GUI-STANDARD.md):
 * every navigable GUI is 54 slots with its header at slot 4.
 * Back is slot 45 (ARROW, "&e\u2190 Back to X", to the parent GUI,
 * or to the /lotus menu from a top-level GUI) and Close is slot 53
 * (BARRIER only, "&c\u2716 Close", bottom-right, always closes;
 * an arrow is never Close). Paged GUIs add Previous 47 (ARROW),
 * the page indicator 49 (BOOK) and Next 51 (SPECTRAL_ARROW);
 * non-paged GUIs may put domain buttons on 47/49/51 instead.
 * The menu root has no Back: slot 45 stays a purple corner.
 * Direct command opens behave exactly like menu opens: Back still
 * goes to the menu, so no GUI is ever a dead end.
 *
 * Origin context: the menu marks a one-shot "opened from menu"
 * token for the player before running "/lotus <command>"; the
 * module GUI that opens consumes it and stores the flag in its
 * holder, propagating it to sub-GUIs. The flag is context, not a
 * different destination: Back/Close slots and targets are the
 * same either way. Tokens expire after {@link #ORIGIN_TTL_MS} so a
 * card whose command opens no GUI (daily, home, boss, ...) can
 * never leak menu origin into a later direct open.
 */
public final class GuiNavigation {
    private GuiNavigation() { }

    public static final int SIZE = 54;
    public static final int HEADER_SLOT = 4;
    public static final int BACK_SLOT = 45;
    public static final int PREV_SLOT = 47;
    public static final int PAGE_SLOT = 49;
    public static final int NEXT_SLOT = 51;
    public static final int CLOSE_SLOT = 53;
    /** Standard nav materials (names; no Bukkit enum needed here). */
    public static final String BACK_MATERIAL = "ARROW";
    public static final String PREV_MATERIAL = "ARROW";
    public static final String PAGE_MATERIAL = "BOOK";
    public static final String NEXT_MATERIAL = "SPECTRAL_ARROW";
    public static final String CLOSE_MATERIAL = "BARRIER";
    public static final long ORIGIN_TTL_MS = 10000L;

    /** Where a top-level GUI was opened from. */
    public enum Origin { MENU, DIRECT }

    private static final Map<UUID, Long> MENU_ORIGIN =
            new ConcurrentHashMap<UUID, Long>();

    /** Menu card click: remember the origin for the GUI it opens. */
    public static void markMenuOrigin(UUID player) {
        if (player != null) {
            MENU_ORIGIN.put(player, Long.valueOf(System.currentTimeMillis()));
        }
    }

    /**
     * Top-level GUI open: true (once) when the menu just sent this
     * player here. Every top-level open consumes, menu or direct,
     * so the token can never apply twice.
     */
    public static boolean consumeMenuOrigin(UUID player) {
        return consumeMenuOriginAt(player, System.currentTimeMillis());
    }

    public static boolean consumeMenuOriginAt(UUID player, long now) {
        if (player == null) return false;
        Long marked = MENU_ORIGIN.remove(player);
        return marked != null && now - marked.longValue() <= ORIGIN_TTL_MS;
    }

    public static void markMenuOriginAt(UUID player, long now) {
        if (player != null) MENU_ORIGIN.put(player, Long.valueOf(now));
    }

    /** Drop any pending token (quit / menu reopened). */
    public static void clearMenuOrigin(UUID player) {
        if (player != null) MENU_ORIGIN.remove(player);
    }

    public static Origin origin(boolean fromMenu) {
        return fromMenu ? Origin.MENU : Origin.DIRECT;
    }

    /** Back button name for a destination, e.g. "Back to Menu". */
    public static String backName(String destination) {
        return "&e\u2190 Back to " + destination;
    }

    /** Back button lore, same on every GUI. */
    public static String backLore() {
        return "&e\u25b6 Click to go back";
    }

    /** Close button name, same on every GUI. */
    public static String closeName() {
        return "&c\u2716 Close";
    }

    /** Close button lore, same on every GUI. */
    public static String closeLore() {
        return "&e\u25b6 Click to close";
    }

    /** Previous-page button name (slot 47, ARROW). */
    public static String prevName() {
        return "&e\u25c0 Previous Page";
    }

    /** Next-page button name (slot 51, SPECTRAL_ARROW). */
    public static String nextName() {
        return "&eNext Page \u25b6";
    }

    /** Page indicator name (slot 49, BOOK), 1-based page. */
    public static String pageName(int page, int pages) {
        return "&ePage " + page + " &7/ " + pages;
    }

    /**
     * Back from a top-level GUI: reopen the menu through its
     * command, so the menu feature toggle, permission and world
     * blacklist rules apply exactly as for /lotus menu. When the
     * menu is blocked the current GUI stays open and Close (53)
     * still works.
     */
    public static void openMenu(Player player) {
        if (player != null) player.performCommand("lotus menu");
    }
}
