package io.github.ik4w4.lotus.core.gui;

import io.github.ik4w4.lotus.core.LotusCorePlugin;
import io.github.ik4w4.lotus.core.api.Difficulty;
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
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * /lotus menu hub: 6 rows, 54 slots (MenuLayout slot table).
 * Profile header slot 4 (purse/level/difficulty), 19 module cards
 * (Skills Shop Quests Jobs Daily Level Perks Enchants Crate
 * Gamble Sell Backpack Pets Boss Claim Home RTP Lobby Rules),
 * Purse/Commands/Difficulty info row 38/40/42, Close BARRIER 53
 * (Level is the slot-13 centrepiece; profile is info only)
 * (the menu is the root: no Back, slot 45 stays a purple corner;
 * every GUI it opens has Back ARROW 45). Frame is the global
 * standard: black border, uniform gray inner fill, purple
 * corners 0/8/45.
 *
 * Module-aware: a card whose plugin (LotusSkills/LotusShop/
 * LotusWorld/LotusEnchants) is absent or disabled renders as a
 * locked teaser card (MenuLayout locked standard, shared with
 * Fabric/NeoForge): gray dye, "✖ Name · locked", description
 * kept, install hint; clicking it plays the denied sound, sends
 * menu-module-missing and the menu stays open. A present card marks the
 * menu-origin token (GuiNavigation), closes the menu and runs
 * "/lotus <command>" as the player; the GUI that opens consumes
 * the token as its opened-from-menu context. Level is
 * LotusCore itself, always present.
 *
 * Text is config-driven (gui.menu.profile/cards/info/close);
 * lore/name placeholders: {player} {balance} {currency} {level}
 * {max_level} {level_xp} {xp_into} {xp_needed} {bar} {next_level}
 * {next_prize} {discount} {difficulty} {skill_xp_mult}
 * {level_xp_mult} {coins_mult} {shop_price_mult}
 * {claim_cost_mult}. Read from the current CoreConfig on every
 * open, so /lotus reload applies live. The old gui.menu.rows and
 * gui.menu.buttons.* keys are ignored.
 *
 * No per-player state is kept. Every click and drag while the
 * menu is open is cancelled, so menu items can never be taken.
 */
public final class MenuGui implements Listener {

    private static final class MenuHolder implements InventoryHolder {
        private Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final LotusCorePlugin plugin;
    private final LevelGui levelGui;
    private final Messages messages;

    public MenuGui(LotusCorePlugin plugin, LevelGui levelGui, Messages messages) {
        this.plugin = plugin;
        this.levelGui = levelGui;
        this.messages = messages;
    }

    /** True when the card's module plugin is installed + enabled. */
    static boolean modulePresent(String module) {
        if ("LotusCore".equals(module)) return true;
        Plugin found = Bukkit.getPluginManager().getPlugin(module);
        return found != null && found.isEnabled();
    }

    public void open(Player player) {
        // The hub is the root: no pending origin may leak past it.
        GuiNavigation.clearMenuOrigin(player.getUniqueId());
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null) {
            return;
        }
        CoreConfig config = plugin.coreConfig();
        MenuHolder holder = new MenuHolder();
        Inventory inv = Bukkit.createInventory(holder, MenuLayout.SIZE,
                Text.color(config.menuTitle));
        holder.inventory = inv;

        ItemStack border = item(config.menuFiller, " ", null);
        ItemStack inner = item(config.menuChecker, " ", null);
        ItemStack corner = item(config.menuCorner, " ", null);
        for (int slot = 0; slot < MenuLayout.SIZE; slot++) {
            int row = slot / 9, col = slot % 9;
            boolean edge = row == 0 || row == 5 || col == 0 || col == 8;
            inv.setItem(slot, edge ? border : inner);
        }
        inv.setItem(0, corner);
        inv.setItem(8, corner);
        // Root GUI: no Back, so 45 keeps its purple corner.
        inv.setItem(MenuLayout.BACK_SLOT, corner);
        // Slot 53 is the Close BARRIER, not a purple corner.

        Map<String, Object> values = placeholders(player, api, config);
        boolean maxLevel = api.level().getLevel(player.getUniqueId())
                >= api.level().getCurve().getMaxLevel();
        // Profile is info only (Level is card 13) and owns only
        // Level/progress/XP: strip the legacy click hint and the
        // duplicated difficulty/discount lines (owned by their
        // own cards) from old live configs at render.
        place(inv, config.buttonProfile, values,
                stripLines(config.buttonProfile.lore,
                        "Level roadmap", "Difficulty:",
                        "Shop discount:"));
        for (MenuLayout.Card card : MenuLayout.CARDS) {
            CoreConfig.Button button = config.menuCards.get(card.id);
            if (button == null) continue;
            if (modulePresent(card.module)) {
                // Level card owns next prize/discount only; strip
                // legacy Level/progress/XP lines that duplicate
                // the profile header from old live configs.
                place(inv, button, values,
                        card.id.equals("level")
                                ? stripLines(maxLevel
                                                ? button.loreMax
                                                : button.lore,
                                        "Level: &b{level}",
                                        "Progress:", "XP: &b{xp_into}")
                                : maxLevel ? button.loreMax : null);
                if (card.id.equals("level")) {
                    // SkyBlock centrepiece: glint + count = level.
                    ItemStack star = inv.getItem(button.slot);
                    if (star != null) {
                        star.setAmount(MenuLayout.levelCount(
                                api.level().getLevel(
                                        player.getUniqueId())));
                        ItemBuilder.glint(star);
                    }
                }
            } else {
                placeMissing(inv, button, card, config, values);
            }
        }
        // Addon cards (LotusAPI.registerMenuCard): free inner slots.
        java.util.List<LotusCoreApi.MenuCard> addonCards = api.menuCards();
        for (int i = 0; i < addonCards.size()
                && i < LotusCoreApi.ADDON_CARD_SLOTS.length; i++) {
            LotusCoreApi.MenuCard card = addonCards.get(i);
            List<String> filled = new ArrayList<String>(card.lore.size());
            for (String line : card.lore) {
                filled.add(Text.fill(line, values));
            }
            Material material = Material.matchMaterial(card.material);
            inv.setItem(LotusCoreApi.ADDON_CARD_SLOTS[i],
                    item(material == null ? Material.STONE : material,
                            Text.fill(card.name, values), filled));
        }
        // Purse owns the balance only; discount lives on the
        // Level card (strip it from old live configs).
        place(inv, config.buttonPurse, values,
                stripLines(config.buttonPurse.lore,
                        "Shop discount:"));
        if (modulePresent("LotusWorld")) {
            place(inv, config.buttonCommands, values);
        } else {
            inv.setItem(config.buttonCommands.slot,
                    item(config.menuMissing,
                            MenuLayout.lockedName("Commands"),
                            MenuLayout.lockedLore(
                                    "Every Lotus command, grouped.",
                                    "LotusWorld", "plugins")));
        }
        place(inv, config.buttonDifficulty, values);
        // Close is always the slot-53 BARRIER with the standard
        // name/lore (GUI standard), whatever an old config says:
        // an arrow is never Close.
        inv.setItem(MenuLayout.CLOSE_SLOT, item(Material.BARRIER,
                GuiNavigation.closeName(),
                java.util.Collections.singletonList(
                        GuiNavigation.closeLore())));

        player.openInventory(inv);
        play(player, config.soundMenuOpen, config);
    }

    /** Lore minus lines containing any marker (legacy strips). */
    private static List<String> stripLines(List<String> lore,
            String... markers) {
        if (lore == null) return null;
        List<String> out = new ArrayList<String>();
        for (String line : lore) {
            boolean strip = false;
            for (String marker : markers) {
                if (line.contains(marker)) strip = true;
            }
            if (!strip) out.add(line);
        }
        return out;
    }

    /** Locked card (MenuLayout standard): teaser + install hint. */
    private void placeMissing(Inventory inv, CoreConfig.Button button,
                              MenuLayout.Card card, CoreConfig config,
                              Map<String, Object> values) {
        List<String> lore = MenuLayout.lockedLore(card.desc,
                card.module, "plugins");
        List<String> filled = new ArrayList<String>(lore.size());
        for (String line : lore) {
            filled.add(Text.fill(line, values));
        }
        inv.setItem(button.slot, item(config.menuMissing,
                MenuLayout.lockedName(Text.strip(
                        Text.fill(button.name, values))), filled));
    }

    private Map<String, Object> placeholders(Player player, LotusCoreApi api,
                                             CoreConfig config) {
        LevelCurve curve = api.level().getCurve();
        long xp = api.level().getLevelXp(player.getUniqueId());
        int level = curve.levelForXp(xp);
        boolean max = level >= curve.getMaxLevel();
        // At max the profile bar reads complete (cum/cum), never 0/0.
        long into = max ? curve.cumulativeXpForLevel(level)
                : curve.xpIntoLevel(xp);
        long needed = max ? into : curve.xpNeededForLevel(level + 1);
        double fraction = needed <= 0L ? 1.0 : (double) into / (double) needed;
        Map<String, Object> values = new HashMap<String, Object>();
        values.put("player", player.getName());
        values.put("balance",
                CoinMath.format(api.economy().getBalance(player.getUniqueId())));
        values.put("coins", values.get("balance"));
        values.put("currency", api.currencyName());
        values.put("level", Integer.toString(level));
        values.put("max_level", Integer.toString(curve.getMaxLevel()));
        values.put("level_xp", CoinMath.format(xp));
        values.put("xp_into", CoinMath.format(into));
        values.put("xp_needed", CoinMath.format(needed));
        values.put("bar", Text.progressBar(fraction, config.progressBarWidth, config.progressBarFilled, config.progressBarEmpty));
        values.put("next_level", Integer.toString(max ? level : level + 1));
        values.put("next_prize", max ? "0"
                : CoinMath.format(curve.scaledPrizeCoinsForLevel(
                        level + 1, api.difficulty().coins)));
        values.put("discount",
                Text.trimDecimal(api.level().getDiscountPercent(player.getUniqueId())));
        Difficulty difficulty = api.difficulty();
        values.put("difficulty", difficulty.preset);
        values.put("profile", api.profile());
        values.put("skill_xp_mult", Difficulty.format(difficulty.skillXp));
        values.put("level_xp_mult", Difficulty.format(difficulty.levelXp));
        values.put("coins_mult", Difficulty.format(difficulty.coins));
        values.put("shop_price_mult", Difficulty.format(difficulty.shopPrice));
        values.put("claim_cost_mult", Difficulty.format(difficulty.claimCost));
        return values;
    }

    private void place(Inventory inv, CoreConfig.Button button,
                       Map<String, Object> values) {
        place(inv, button, values, null);
    }

    private void place(Inventory inv, CoreConfig.Button button,
                       Map<String, Object> values, List<String> loreOverride) {
        placeAt(inv, button.slot, button.material, button, values,
                loreOverride);
    }

    private void placeAt(Inventory inv, int slot, Material material,
                         CoreConfig.Button button,
                         Map<String, Object> values) {
        placeAt(inv, slot, material, button, values, null);
    }

    private void placeAt(Inventory inv, int slot, Material material,
                         CoreConfig.Button button,
                         Map<String, Object> values,
                         List<String> loreOverride) {
        List<String> lore = loreOverride != null ? loreOverride : button.lore;
        List<String> filled = new ArrayList<String>(lore.size());
        for (String line : lore) {
            filled.add(Text.fill(line, values));
        }
        inv.setItem(slot, item(material,
                Text.fill(button.name, values), filled));
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof MenuHolder)) {
            return;
        }
        // Cancel everything, including shift/number/double-click
        // collect from the player's own inventory below the menu.
        event.setCancelled(true);
        // Only plain left/right activate: double/middle/number-key/
        // drop/swap/shift clicks must never fire a button twice or
        // by accident (preset apply, menu command, page turn).
        if (event.getClick() != org.bukkit.event.inventory.ClickType.LEFT
                && event.getClick() != org.bukkit.event.inventory.ClickType.RIGHT) return;
        if (!(event.getWhoClicked() instanceof Player)
                || event.getRawSlot() >= event.getInventory().getSize()) {
            return;
        }
        Player player = (Player) event.getWhoClicked();
        CoreConfig config = plugin.coreConfig();
        int slot = event.getRawSlot();

        if (slot == MenuLayout.CLOSE_SLOT) {
            play(player, config.soundMenuClick, config);
            player.closeInventory();
            return;
        }
        if (slot == config.buttonCommands.slot) {
            if (!modulePresent("LotusWorld")) {
                play(player, config.soundMenuDenied, config);
                if (messages != null) {
                    messages.send(player, "menu-module-missing",
                            "module", "LotusWorld", "card", "Commands",
                            "folder", "plugins");
                }
                return;
            }
            play(player, config.soundMenuClick, config);
            player.closeInventory();
            player.performCommand("lotus commands");
            return;
        }
        if (slot == config.buttonPurse.slot) {
            play(player, config.soundMenuClick, config);
            player.closeInventory();
            player.performCommand("lotus balance");
            return;
        }
        if (slot == config.buttonDifficulty.slot) {
            play(player, config.soundMenuClick, config);
            showDifficulty(player, config);
            return;
        }
        LotusCoreApi api = LotusCoreApi.get();
        if (api != null) {
            java.util.List<LotusCoreApi.MenuCard> addonCards = api.menuCards();
            for (int i = 0; i < addonCards.size()
                    && i < LotusCoreApi.ADDON_CARD_SLOTS.length; i++) {
                if (slot != LotusCoreApi.ADDON_CARD_SLOTS[i]) continue;
                play(player, config.soundMenuClick, config);
                GuiNavigation.markMenuOrigin(player.getUniqueId());
                player.closeInventory();
                player.performCommand("lotus " + addonCards.get(i).command);
                return;
            }
        }
        for (MenuLayout.Card card : MenuLayout.CARDS) {
            CoreConfig.Button button = config.menuCards.get(card.id);
            if (button == null || slot != button.slot) continue;
            if (!modulePresent(card.module)) {
                play(player, config.soundMenuDenied, config);
                if (messages != null) {
                    messages.send(player, "menu-module-missing",
                            "module", card.module,
                            "card", Text.strip(button.name),
                            "folder", "plugins");
                }
                return;
            }
            play(player, config.soundMenuClick, config);
            if (card.opensGui()) {
                GuiNavigation.markMenuOrigin(player.getUniqueId());
            }
            player.closeInventory();
            player.performCommand("lotus " + card.command);
            return;
        }
    }

    /** Difficulty card click: details in chat, admin hint for admins. */
    private void showDifficulty(Player player, CoreConfig config) {
        player.closeInventory();
        if (messages == null) {
            return;
        }
        LotusCoreApi api = LotusCoreApi.get();
        Difficulty difficulty = api != null ? api.difficulty() : config.difficulty;
        messages.send(player, "difficulty-header", "preset", difficulty.preset);
        messages.send(player, "difficulty-row",
                "preset", difficulty.preset,
                "skill_xp", Difficulty.format(difficulty.skillXp),
                "level_xp", Difficulty.format(difficulty.levelXp),
                "coins", Difficulty.format(difficulty.coins),
                "shop_price", Difficulty.format(difficulty.shopPrice),
                "claim_cost", Difficulty.format(difficulty.claimCost),
                "current", " &a(current)");
        if (player.hasPermission(config.permissionAdmin)) {
            messages.send(player, "difficulty-admin-hint");
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof MenuHolder) {
            event.setCancelled(true);
        }
    }

    private static void play(Player player, Sound sound, CoreConfig config) {
        if (sound != null) {
            player.playSound(player.getLocation(), sound,
                    config.soundVolume, config.soundPitch);
        }
    }

    private static ItemStack item(org.bukkit.Material material, String name,
                                  List<String> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(Text.color(name));
            if (lore != null) {
                List<String> coloured = new ArrayList<String>(lore.size());
                for (String line : lore) {
                    coloured.add(Text.color(line));
                }
                meta.setLore(Text.compactLore(coloured));
            }
            ItemBuilder.hideVanillaLore(meta);
            stack.setItemMeta(meta);
        }
        return stack;
    }
}
