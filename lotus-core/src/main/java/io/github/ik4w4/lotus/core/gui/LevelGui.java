package io.github.ik4w4.lotus.core.gui;

import io.github.ik4w4.lotus.core.LotusCorePlugin;
import io.github.ik4w4.lotus.core.api.GuiNavigation;
import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.config.CoreConfig;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.core.level.LevelCurve;
import io.github.ik4w4.lotus.core.util.ItemBuilder;
import io.github.ik4w4.lotus.core.util.Messages;
import io.github.ik4w4.lotus.core.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * /level roadmap GUI: 21 levels/page, exact prize lore.
 * Global frame: black border, uniform gray inner fill, purple
 * corners 0/8 only (45 is Back, 53 is Close). Header slot 4,
 * level grid 10-16/19-25/28-34. Claimed/next/locked/milestone
 * are distinct item silhouettes (emerald / gold block / coal /
 * nether star), never tinted panes, so a client pack tinting
 * panes cannot hide the state. Legend samples row 4
 * (37 claimed, 39 next, 41 locked, 43 milestone); nav row 5:
 * Back-to-Menu ARROW 45, Previous ARROW 47, page BOOK 49,
 * Next SPECTRAL_ARROW 51, Close BARRIER 53
 * (docs/GUI-STANDARD.md).
 */
public final class LevelGui implements Listener {
    static final class Holder implements InventoryHolder {
        Inventory inv; int page; int pages; boolean fromMenu;
        public Inventory getInventory() { return inv; }
    }
    private final LotusCorePlugin plugin;
    private final Messages messages;
    public LevelGui(LotusCorePlugin plugin, Messages messages) {
        this.plugin = plugin; this.messages = messages;
    }
    public static int pages(int maxLevel) {
        return Math.max(1, (maxLevel - 2 + 21) / 21);
    }
    public static int pageForLevel(int level, int maxLevel) {
        int next = Math.min(maxLevel, level + 1);
        return Math.max(0, Math.min(pages(maxLevel) - 1, (next - 2) / 21));
    }
    /**
     * Stack count for a roadmap level icon: the level itself while it
     * fits a stack (2..64), else 1. Capping at 64 made every icon on
     * pages 5-6 (Lv86-106+) read "64" and look identical; above 64
     * the name/lore carry the level, the count stays a plain 1.
     * Header, legend and nav icons are always count 1.
     */
    public static int roadmapCount(int level) {
        return level >= 1 && level <= 64 ? level : 1;
    }
    /** Milestone levels get their own material + lore line. */
    public static boolean isMilestone(int level, int maxLevel) {
        return level % 10 == 0 || level == maxLevel;
    }
    /** Command open: consumes the menu-origin token, if any. */
    public void open(Player player) {
        open(player, GuiNavigation.consumeMenuOrigin(player.getUniqueId()));
    }
    /** Open with known origin (menu profile/level-info click). */
    public void open(Player player, boolean fromMenu) {
        LotusCoreApi api = LotusCoreApi.get(); if (api == null) return;
        open(player, pageForLevel(api.level().getLevel(player.getUniqueId()),
                api.level().getCurve().getMaxLevel()), fromMenu);
    }
    public void open(Player player, int page) {
        open(player, page,
                GuiNavigation.consumeMenuOrigin(player.getUniqueId()));
    }
    private void open(Player player, int page, boolean fromMenu) {
        LotusCoreApi api = LotusCoreApi.get(); if (api == null) return;
        CoreConfig c = plugin.coreConfig();
        LevelCurve curve = api.level().getCurve();
        int max = curve.getMaxLevel();
        int pages = pages(max);
        page = Math.max(0, Math.min(pages - 1, page));
        long xp = api.level().getLevelXp(player.getUniqueId());
        int level = curve.levelForXp(xp);
        boolean maxed = level >= max;
        long into = maxed ? 0 : curve.xpIntoLevel(xp);
        long needed = maxed ? 0 : curve.xpNeededForLevel(level + 1);
        double frac = needed <= 0 ? 1.0 : (double) into / (double) needed;
        Holder h = new Holder(); h.page = page; h.pages = pages;
        h.fromMenu = fromMenu;
        Inventory inv = Bukkit.createInventory(h, 54, Text.color(Text.fill(c.levelGuiTitle,
                "page", page + 1, "pages", pages, "level", level, "max", max)));
        h.inv = inv;
        ItemStack filler = item(c.levelGuiFiller, " ", null, 1, false);
        ItemStack checker = item(c.levelGuiChecker, " ", null, 1, false);
        ItemStack corner = item(c.levelGuiCorner, " ", null, 1, false);
        for (int i = 0; i < 54; i++) {
            int row = i / 9, col = i % 9;
            boolean border = row == 0 || row == 5 || col == 0 || col == 8;
            inv.setItem(i, border ? filler : checker);
        }
        inv.setItem(0, corner); inv.setItem(8, corner);
        // Header card slot 4
        inv.setItem(GuiNavigation.HEADER_SLOT, item(c.levelGuiHeader,
                messages.get("gui-level-header-name", "level", level, "max", max),
                messages.getList(maxed ? "gui-level-header-lore-max"
                        : "gui-level-header-lore",
                        "level", level, "max", max,
                        "bar", Text.progressBar(frac, c.progressBarWidth, c.progressBarFilled, c.progressBarEmpty),
                        "into", CoinMath.format(into), "needed", CoinMath.format(needed),
                        "percent", Math.round(frac * 100.0),
                        "balance", CoinMath.format(api.economy().getBalance(player.getUniqueId())),
                        "currency", api.currencyName(),
                        "discount", Text.trimDecimal(api.level().getDiscountPercent(player.getUniqueId())),
                        "next", maxed ? level : level + 1,
                        "next_prize", maxed ? "0" : CoinMath.format(curve.scaledPrizeCoinsForLevel(level + 1, api.difficulty().coins))),
                1, false)); // header count 1: level is in name/lore
        int start = 2 + page * 21;
        for (int i = 0; i < 21; i++) {
            int lv = start + i;
            if (lv > max) break;
            int slot = 10 + (i / 7) * 9 + (i % 7);
            boolean claimed = lv <= level, next = lv == level + 1;
            Material mat = claimed ? c.levelGuiClaimed : next ? c.levelGuiNext : c.levelGuiLocked;
            boolean milestone = isMilestone(lv, max);
            if (milestone) {
                mat = claimed ? c.levelGuiMilestoneClaimed : c.levelGuiMilestone;
            }
            // Prize line is the exact scaled total granted; the
            // milestone line is the part already included in it
            // (MenuLayout.roadmapLevelLore shape), never a second
            // amount to add. Bonus line only when a bonus exists
            // (10/25/50/75/100/120 by default), never "+0".
            long prizeTotal = curve.scaledPrizeCoinsForLevel(
                    lv, api.difficulty().coins);
            long bonus = io.github.ik4w4.lotus.core.api.Difficulty
                    .scale(curve.milestoneBonusForLevel(lv),
                            api.difficulty().coins);
            List<String> lore = new ArrayList<String>(messages.getList("gui-level-lore",
                    "prize", CoinMath.format(prizeTotal),
                    "currency", api.currencyName(),
                    "xp", CoinMath.format(curve.cumulativeXpForLevel(lv)),
                    "discount", Text.trimDecimal(curve.discountPercentForLevel(lv))));
            if (bonus > 0L) {
                // Right after the prize line it belongs to.
                lore.addAll(Math.min(1, lore.size()),
                        messages.getList("gui-level-milestone-line",
                                "bonus", CoinMath.format(bonus),
                                "currency", api.currencyName()));
            }
            if (lv == c.telekinesisUnlockLevel) {
                lore.addAll(messages.getList("gui-level-telekinesis-line"));
            }
            lore.add("");
            lore.addAll(messages.getList(claimed ? "gui-level-claimed"
                    : next ? "gui-level-next" : "gui-level-locked"));
            inv.setItem(slot, item(mat,
                    messages.get(claimed ? "gui-level-name-claimed"
                            : next ? "gui-level-name-next"
                            : "gui-level-name-locked",
                            "level", lv),
                    lore, roadmapCount(lv), next));
        }
        // Legend row: real sample items, same materials as the
        // grid, each labelled claimed/next/locked/milestone.
        inv.setItem(37, item(c.levelGuiClaimed,
                messages.get("gui-level-legend-claimed-name"),
                messages.getList("gui-level-legend-claimed-lore"), 1, false));
        inv.setItem(39, item(c.levelGuiNext,
                messages.get("gui-level-legend-next-name"),
                messages.getList("gui-level-legend-next-lore"), 1, true));
        inv.setItem(41, item(c.levelGuiLocked,
                messages.get("gui-level-legend-locked-name"),
                messages.getList("gui-level-legend-locked-lore"), 1, false));
        inv.setItem(43, item(c.levelGuiMilestone,
                messages.get("gui-level-legend-milestone-name"),
                messages.getList("gui-level-legend-milestone-lore"), 1, false));
        // Nav row (standard, never themed by legacy config keys):
        // Back ARROW 45, Previous ARROW 47, page BOOK 49,
        // Next SPECTRAL_ARROW 51, Close BARRIER 53. No arrow on a
        // dead direction: gray pane instead.
        inv.setItem(GuiNavigation.BACK_SLOT, item(Material.ARROW,
                GuiNavigation.backName("Menu"),
                java.util.Collections.singletonList(
                        GuiNavigation.backLore()), 1, false));
        inv.setItem(GuiNavigation.PREV_SLOT, page > 0
                ? item(Material.ARROW, GuiNavigation.prevName(),
                        java.util.Collections.singletonList(
                                "&e\u25b6 Click: previous page"),
                        1, false)
                : checker);
        int end = Math.min(max, start + 20);
        inv.setItem(GuiNavigation.PAGE_SLOT, item(Material.BOOK,
                GuiNavigation.pageName(page + 1, pages),
                java.util.Arrays.asList(
                        "&7Levels &f" + start + "-" + end
                                + " &7of &f" + max),
                page + 1, false));
        inv.setItem(GuiNavigation.NEXT_SLOT, page < pages - 1
                ? item(Material.SPECTRAL_ARROW, GuiNavigation.nextName(),
                        java.util.Collections.singletonList(
                                "&e\u25b6 Click: next page"),
                        1, false)
                : checker);
        inv.setItem(GuiNavigation.CLOSE_SLOT, item(Material.BARRIER,
                GuiNavigation.closeName(),
                java.util.Collections.singletonList(
                        GuiNavigation.closeLore()), 1, false));
        player.openInventory(inv);
        play(player, c.soundMenuOpen, c);
    }
    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder)) return;
        event.setCancelled(true);
        // Only plain left/right activate: double/middle/number-key/
        // drop/swap/shift clicks must never fire a button twice or
        // by accident (preset apply, menu command, page turn).
        if (event.getClick() != org.bukkit.event.inventory.ClickType.LEFT
                && event.getClick() != org.bukkit.event.inventory.ClickType.RIGHT) return;
        if (!(event.getWhoClicked() instanceof Player)) return;
        if (event.getRawSlot() >= event.getInventory().getSize()) return;
        Player player = (Player) event.getWhoClicked();
        Holder h = (Holder) event.getInventory().getHolder();
        CoreConfig c = plugin.coreConfig();
        play(player, c.soundMenuClick, c);
        int slot = event.getRawSlot();
        if (slot == GuiNavigation.BACK_SLOT) {
            // Back to menu via command so menu feature/blacklist
            // rules apply; same for direct opens (never a dead end).
            GuiNavigation.openMenu(player);
        } else if (slot == GuiNavigation.CLOSE_SLOT) {
            player.closeInventory();
        } else if (slot == GuiNavigation.PREV_SLOT && h.page > 0) {
            open(player, h.page - 1, h.fromMenu);
        } else if (slot == GuiNavigation.NEXT_SLOT
                && h.page < h.pages - 1) {
            open(player, h.page + 1, h.fromMenu);
        }
    }
    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) event.setCancelled(true);
    }
    private static void play(Player p, Sound s, CoreConfig c) {
        if (s != null) p.playSound(p.getLocation(), s, c.soundVolume, c.soundPitch);
    }
    private static ItemStack item(Material m, String name, List<String> lore, int count, boolean glint) {
        ItemStack st = new ItemStack(m, Math.max(1, Math.min(64, count)));
        ItemMeta meta = st.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(Text.color(name));
            if (lore != null) {
                List<String> coloured = new ArrayList<String>(lore.size());
                for (String line : lore) coloured.add(Text.color(line));
                meta.setLore(Text.compactLore(coloured));
            }
            if (glint) {
                Enchantment e = Enchantment.getByKey(NamespacedKey.minecraft("unbreaking"));
                if (e == null) e = Enchantment.getByKey(NamespacedKey.minecraft("durability"));
                if (e != null) meta.addEnchant(e, 1, true);
            }
            ItemBuilder.hideVanillaLore(meta);
            st.setItemMeta(meta);
        }
        return st;
    }
}
