package io.github.ik4w4.lotus.world;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/**
 * /lotus boss GUI (54 slots, canonical frame: black border, gray
 * inner, purple corners 0/8, header 4, Back arrow 45 to the /lotus
 * menu, Legend book 49, Close barrier 53; docs/GUI-STANDARD.md).
 * Summon Warden 21 / Wither 23, status/cooldown clock 31. Top-level
 * GUI: menu card, /lotus boss, or the /boss short alias.
 */
public final class BossGui {
    static final class Holder implements InventoryHolder {
        boolean fromMenu;
        Inventory inventory;
        public Inventory getInventory() { return inventory; }
    }

    private final LotusWorldPlugin plugin;

    public BossGui(LotusWorldPlugin plugin) { this.plugin = plugin; }

    /** Top-level open: consumes the menu-origin token, if any. */
    public void open(Player player) {
        open(player, LotusRouter.consumeMenuOrigin(player));
    }

    private void open(Player player, boolean fromMenu) {
        if (!plugin.bossService.gate(player)) return;
        if (!player.hasPermission("lotus.world.boss")) {
            plugin.sendMessage(player, "no-permission");
            plugin.playSound(player, "error");
            return;
        }
        WorldConfig cfg = plugin.cfg;
        Holder holder = new Holder();
        holder.fromMenu = fromMenu;
        holder.inventory = Bukkit.createInventory(holder, 54,
                WorldMath.colorize(cfg.bossTitle));
        Inventory inv = holder.inventory;
        frame(inv);
        // All card wording comes from WorldMath.Lore, shared with
        // the mod so both platforms read identically. Pool and
        // Level XP are the difficulty-scaled amounts actually paid.
        long pool = plugin.bossService.bossPool();
        long levelXp = WorldDifficulty.scale(cfg.bossLevelXp,
                WorldDifficulty.levelXp());
        inv.setItem(4, item(Material.WITHER_SKELETON_SKULL,
                "&c&l\u2726 LOTUS BOSS \u2726",
                WorldMath.Lore.bossHeader(pool,
                        plugin.bossService.crateKeyAvailable(),
                        cfg.bossCrateKeyEach, cfg.bossCooldownMinutes)));
        Material shrieker = Material.matchMaterial("SCULK_SHRIEKER");
        inv.setItem(21, item(shrieker == null
                        ? Material.CRYING_OBSIDIAN : shrieker,
                WorldMath.Lore.bossSummonTitle(true),
                WorldMath.Lore.bossSummon(cfg.bossHpBase,
                        cfg.bossHpPerExtra)));
        inv.setItem(23, item(Material.WITHER_SKELETON_SKULL,
                WorldMath.Lore.bossSummonTitle(false),
                WorldMath.Lore.bossSummon(cfg.bossHpBase,
                        cfg.bossHpPerExtra)));
        long cdLeft = plugin.bossService.bossCooldownLeftMs(player);
        boolean active = plugin.bossService.bossActive();
        inv.setItem(31, item(Material.CLOCK,
                WorldMath.Lore.bossClockTitle(active),
                WorldMath.Lore.bossClock(active, cdLeft,
                        player.isOp())));
        inv.setItem(49, item(Material.BOOK, "&e&lLegend",
                WorldMath.Lore.bossLegend(cfg.bossMinDamagePercent,
                        levelXp)));
        inv.setItem(LotusRouter.BACK_SLOT, item(Material.ARROW,
                "&e← Back to Menu", "&e▶ Click to go back"));
        inv.setItem(LotusRouter.CLOSE_SLOT, item(Material.BARRIER,
                "&c✖ Close", "&e▶ Click to close"));
        player.openInventory(inv);
        plugin.playSound(player, "click");
    }

    /** Canonical frame: black border, gray inner, purple corners 0/8. */
    private void frame(Inventory inv) {
        ItemStack black = item(Material.BLACK_STAINED_GLASS_PANE, " ");
        ItemStack gray = item(Material.GRAY_STAINED_GLASS_PANE, " ");
        ItemStack purple = item(Material.PURPLE_STAINED_GLASS_PANE, " ");
        for (int slot = 0; slot < 54; slot++) {
            int row = slot / 9, col = slot % 9;
            boolean border = row == 0 || row == 5 || col == 0 || col == 8;
            inv.setItem(slot, border ? black : gray);
        }
        inv.setItem(0, purple);
        inv.setItem(8, purple);
    }

    private ItemStack item(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material == null
                || !material.isItem() ? Material.STONE : material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(WorldMath.colorize(name));
            List<String> lines = new ArrayList<String>();
            for (String line : lore) lines.add(WorldMath.colorize(line));
            meta.setLore(io.github.ik4w4.lotus.core.util.Text
                    .compactLore(lines));
            // Hide vanilla tooltip sections like every Lotus GUI.
            io.github.ik4w4.lotus.core.util.ItemBuilder
                    .hideVanillaLore(meta);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public boolean isBossGui(Inventory inventory) {
        return inventory != null
                && inventory.getHolder() instanceof Holder;
    }

    /** Close every open Boss GUI (reload: no stale config clicks). */
    public void closeAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (isBossGui(p.getOpenInventory().getTopInventory())) {
                p.closeInventory();
            }
        }
    }

    public void onClick(InventoryClickEvent event) {
        if (!isBossGui(event.getInventory())) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player player = (Player) event.getWhoClicked();
        // Re-check on click: revoking lotus.world.use (or the boss
        // node) closes the GUI path too.
        if (!player.hasPermission("lotus.world.use")
                || !player.hasPermission("lotus.world.boss")) {
            player.closeInventory();
            return;
        }
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= event.getInventory().getSize()) return;
        // Only plain left/right clicks act (no shift/number-key/
        // double-click collect summoning twice).
        if (event.getClick() != ClickType.LEFT
                && event.getClick() != ClickType.RIGHT) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;
        plugin.playSound(player, "click");
        Holder holder = (Holder) event.getInventory().getHolder();
        if (slot == LotusRouter.CLOSE_SLOT) {
            player.closeInventory();
            return;
        }
        if (slot == LotusRouter.BACK_SLOT) {
            LotusRouter.openMenu(player);
            return;
        }
        if (slot == 21 || slot == 23) {
            if (plugin.bossService.summonBoss(player,
                    slot == 21 ? "warden" : "wither")) {
                player.closeInventory();
            } else {
                open(player, holder.fromMenu);
            }
        }
    }
}
