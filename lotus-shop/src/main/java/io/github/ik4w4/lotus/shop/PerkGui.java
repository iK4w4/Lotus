package io.github.ik4w4.lotus.shop;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Perks GUI remake: one 6-row (54-slot) SkyBlock-style menu.
 *
 * Layout: category tabs across the top row (slots 2/3/5/6, selected
 * tab glows), Purse header centre (slot 4, live balance + progress +
 * exact remaining sink), perk grid in rows 1-4 (spaced 3-per-row
 * for the default 6 per category, dense 7-wide for larger custom
 * categories), Back-to-Menu slot 45, category summary slot 49,
 * Close barrier slot 53 (docs/GUI-STANDARD.md; perks is top-level,
 * opened from the menu card or /lotus perks, never from the shop).
 * slot is filler: black border, uniform dark-gray inner fill,
 * purple corners only - no sparse empty slots. Every display icon hides all
 * vanilla tooltip sections (ShopGuiStyle.displayFlags), so only
 * the custom name/lore shows; numbers are comma-grouped.
 *
 * Perk lore (docs/LORE-STANDARD.md): description, tier pips +
 * roman tier/max + ON/OFF inline, exact current effect, exact
 * next effect, exact difficulty-scaled price + remaining-to-max
 * (red when unaffordable), one click action per line, bold
 * rarity + category footer. Title colour = owned-tier rarity.
 * Owned-and-on perks
 * glow; stack amount is always 1 (tier is in the name + pips).
 *
 * Clicks: left-click buys/upgrades, right-click toggles an owned
 * perk (shift-click is a toggle alias), tabs switch category,
 * Back returns to the menu, Close closes. The holder carries the
 * opened-from-menu flag across tabs and buy refreshes. All
 * clicks/drags are cancelled; only
 * plain left/right/shift clicks inside the GUI act.
 */
public final class PerkGui implements Listener {
    public interface BackAction { void back(Player player); }

    static final int SIZE = 54;
    static final int[] TAB_SLOTS = {2, 3, 5, 6};
    static final int HEADER_SLOT = 4;
    static final int SUMMARY_SLOT = 49;
    static final int BACK_SLOT = LotusRouter.BACK_SLOT;
    static final int CLOSE_SLOT = LotusRouter.CLOSE_SLOT;
    static final int GRID_CAPACITY = 28;

    static final class Holder implements InventoryHolder {
        String category;
        boolean fromMenu;
        UUID owner;
        int generation;
        Inventory inventory;
        public Inventory getInventory() { return inventory; }
    }

    private final LotusShopPlugin plugin;
    private final ShopService service;
    private final BackAction backAction;
    private int generation = 0;

    public PerkGui(LotusShopPlugin plugin, ShopService service,
                   BackAction backAction) {
        this.plugin = plugin;
        this.service = service;
        this.backAction = backAction;
    }

    private ShopCatalog catalog() { return service.catalog(); }
    private ShopConfig settings() { return service.settings(); }

    // ---------- layout (pure, unit-tested) ----------
    /**
     * Grid slots for count perks in rows 1-4. Up to 12: spaced
     * 3-per-row (columns 2/4/6, short last row centred), vertically
     * centred - the default 6 land on 20,22,24,29,31,33. Above 12:
     * dense 7-wide rows. Never tab/purse/summary/back/filler-border
     * slots, never duplicates, capped at GRID_CAPACITY.
     */
    static int[] perkSlots(int count) {
        int n = Math.max(0, Math.min(count, GRID_CAPACITY));
        int[] slots = new int[n];
        if (n == 0) return slots;
        if (n <= 12) {
            int rows = (n + 2) / 3;
            int firstRow = 1 + (4 - rows) / 2;
            int index = 0;
            for (int r = 0; r < rows; r++) {
                int inRow = Math.min(3, n - index);
                int[] cols = inRow == 3 ? new int[]{2, 4, 6}
                        : inRow == 2 ? new int[]{3, 5} : new int[]{4};
                for (int c = 0; c < inRow; c++) {
                    slots[index++] = (firstRow + r) * 9 + cols[c];
                }
            }
            return slots;
        }
        int rows = (n + 6) / 7;
        int firstRow = 1 + (4 - rows) / 2;
        int index = 0;
        for (int r = 0; r < rows; r++) {
            int inRow = Math.min(7, n - index);
            int startCol = (9 - inRow) / 2;
            for (int c = 0; c < inRow; c++) {
                slots[index++] = (firstRow + r) * 9 + startCol + c;
            }
        }
        return slots;
    }

    /**
     * Filler material name for a slot (global GUI standard):
     * purple corners only, black border, uniform dark-gray inner.
     * Pure + unit-tested; fill() renders exactly this.
     */
    static String fillerMaterial(int slot) {
        int row = slot / 9, col = slot % 9;
        boolean edgeRow = row == 0 || row == 5;
        boolean edgeCol = col == 0 || col == 8;
        if (edgeRow && edgeCol) return "PURPLE_STAINED_GLASS_PANE";
        if (edgeRow || edgeCol) return "BLACK_STAINED_GLASS_PANE";
        return "GRAY_STAINED_GLASS_PANE";
    }

    /** Perk icon stack amount: always 1, tier lives in lore pips. */
    static int perkIconCount(int tier) { return 1; }

    static int tabIndexAt(int slot) {
        for (int i = 0; i < TAB_SLOTS.length; i++) {
            if (TAB_SLOTS[i] == slot) return i;
        }
        return -1;
    }

    // ---------- lore (pure, unit-tested) ----------
    /**
     * Exact perk lore. Effect text and prices come from the same
     * config values the effect code uses, so lore can never promise
     * a different number. secondWindLeftMs/cooldown only feed the
     * Second Wind recharge line (pass 0 for other perks).
     */
    static List<String> loreLines(ShopCatalog.Perk perk, int tier,
                                  boolean on, long balance,
                                  long secondWindLeftMs) {
        return loreLines(perk, tier, on, balance, secondWindLeftMs,
                ShopDifficulty.shopPrice());
    }

    /**
     * Lore-standard card: description, pips + ON/OFF, Now/Next
     * plain effect lines, exact scaled price, one click action
     * per line, blank, rarity + category footer. shopPrice is
     * the difficulty multiplier (super-easy 0.75) so tests can
     * assert exact scaled prices. Pure + idempotent: same input
     * always rebuilds the identical lore, footer exactly once.
     */
    static List<String> loreLines(ShopCatalog.Perk perk, int tier,
                                  boolean on, long balance,
                                  long secondWindLeftMs,
                                  double shopPrice) {
        List<String> lore = new ArrayList<String>();
        if (!perk.desc.isEmpty()) lore.add("&7" + perk.desc);
        boolean maxed = tier >= perk.maxTier();
        if (tier <= 0) {
            lore.add("&7Tier " + PerkMath.tierPips(0, perk.maxTier())
                    + " &cNot owned");
        } else {
            String line = "&7Tier "
                    + PerkMath.tierPips(tier, perk.maxTier())
                    + " &a" + PerkMath.roman(tier) + "&7/&f"
                    + PerkMath.roman(perk.maxTier())
                    + " &f· " + (on ? "&aON" : "&cOFF")
                    + (maxed ? " &6MAX" : "");
            if (perk.id.equals("second_wind")) {
                line += secondWindLeftMs <= 0
                        ? " &f· &aReady"
                        : " &f· &eRecharging, "
                                + (secondWindLeftMs / 60000L + 1)
                                + " minutes";
            }
            lore.add(line);
            lore.add("&7Now: &f" + perk.tierDescForTier(tier));
        }
        if (!perk.enabled) {
            if (!maxed) {
                lore.add("&7Next: &f" + perk.tierDescForTier(tier + 1));
            }
            lore.add("&c✖ Disabled · tier kept");
        } else if (!maxed) {
            long price = PerkMath.scaledPrice(perk.nextPrice(tier),
                    shopPrice);
            lore.add("&7Next: &f" + perk.tierDescForTier(tier + 1));
            long remaining = PerkMath.remainingCostScaled(
                    perk.prices, tier, shopPrice);
            lore.add("&7Price: " + (balance >= price ? "&6" : "&c")
                    + CoinMath.format(price) + " Coins"
                    + (remaining > price
                            ? " &f· &7to max &6"
                                    + CoinMath.format(remaining)
                            : ""));
        }
        if (tier <= 0) {
            if (perk.enabled) {
                lore.add("&e▶ Left-click: buy Tier I");
            }
        } else {
            if (!maxed && perk.enabled) {
                lore.add("&e▶ Left-click: upgrade to Tier "
                        + PerkMath.roman(tier + 1));
            }
            lore.add("&e▶ Right-click: turn "
                    + (on ? "off" : "on"));
        }
        lore.add("");
        String rarity = PerkMath.rarityForTier(tier);
        lore.add(PerkMath.rarityColor(rarity) + "&l✦ " + rarity
                + " · " + categoryLabel(perk.category) + " PERK ✦");
        return lore;
    }

    /** Footer category label, e.g. combat -> COMBAT. */
    static String categoryLabel(String category) {
        return category == null ? "PERK"
                : category.toUpperCase(java.util.Locale.ROOT);
    }

    /**
     * Card title: rarity colour + bold + plain perk name (+ roman
     * tier when owned), per lore standard. Config name colours
     * still apply in chat messages, not on the card.
     */
    static String titleLine(ShopCatalog.Perk perk, int tier) {
        String plain = ShopText.strip(ShopText.color(perk.name));
        return PerkMath.rarityColor(PerkMath.rarityForTier(tier))
                + "&l" + plain
                + (tier > 0 ? " " + PerkMath.roman(tier) : "");
    }

    /** True when any tier of this perk grants a potion effect. */
    static boolean hasPotionEffect(ShopCatalog.Perk perk) {
        if (perk.effect != null && !perk.effect.isEmpty()) return true;
        for (String effects : perk.effects) {
            if (effects != null && !effects.isEmpty()) return true;
        }
        return false;
    }

    // ---------- opening ----------
    public void open(Player player) {
        List<String> categories = categoriesPresent();
        open(player, categories.isEmpty() ? "combat" : categories.get(0),
                LotusRouter.consumeMenuOrigin(player));
    }

    public void open(Player player, String category) {
        open(player, category, LotusRouter.consumeMenuOrigin(player));
    }

    private void open(Player player, String category, boolean fromMenu) {
        if (!service.gate(player, "perks")) return;
        List<String> categories = categoriesPresent();
        String selected = category;
        if (selected == null || !categories.contains(selected)) {
            selected = categories.isEmpty() ? "combat" : categories.get(0);
        }
        Holder holder = new Holder();
        holder.category = selected; holder.fromMenu = fromMenu;
        holder.owner = player.getUniqueId();
        holder.generation = generation;
        String titleTemplate = settings().title("perks-category",
                "&d&l✦ PERKS ✦ &7{category}");
        if (!titleTemplate.contains("{category}")) {
            titleTemplate = titleTemplate + " &7{category}";
        }
        String title = ShopText.apply(titleTemplate,
                "category", PerkDefaults.categoryName(selected),
                "player", player.getName());
        Inventory inv = Bukkit.createInventory(holder, SIZE,
                ShopText.color(title));
        holder.inventory = inv;
        fill(inv);
        ShopStore.State state = service.store().state(player.getUniqueId());
        long balance = LotusCoreApi.get().economy()
                .getBalance(player.getUniqueId());

        // Category tabs (top row).
        for (int i = 0; i < PerkDefaults.CATEGORIES.length; i++) {
            String cat = PerkDefaults.CATEGORIES[i];
            List<ShopCatalog.Perk> perks = catalog().perksInCategory(cat);
            // Empty custom category: no tab at all (filler stays),
            // never a 0/0 tab that resets the selection on click.
            if (perks.isEmpty()) continue;
            int owned = 0, tiers = 0, maxTiers = 0;
            for (ShopCatalog.Perk perk : perks) {
                int tier = state.perkTier(perk.id);
                if (tier > 0) owned++;
                tiers += tier;
                maxTiers += perk.maxTier();
            }
            boolean isSelected = cat.equals(selected);
            Material iconMaterial = ShopCatalog.material(
                    PerkDefaults.categoryIcon(cat));
            // Tab owns category progress only; money totals live
            // on the purse, click help on the legend (no repeats).
            ItemStack tab = icon(
                    iconMaterial == null ? Material.PAPER : iconMaterial,
                    PerkDefaults.categoryName(cat),
                    "&7Owned: &a" + owned + "&7/&f" + perks.size()
                            + " &f· &7Tiers: &a" + tiers + "&7/&f"
                            + maxTiers,
                    isSelected ? "&a▶ Selected"
                            : "&e▶ Click to view");
            if (isSelected) glow(tab);
            inv.setItem(TAB_SLOTS[i], tab);
        }

        // Purse header (top-right): live balance + exact progress.
        int ownedTotal = 0, tiersTotal = 0, maxTiersTotal = 0;
        for (ShopCatalog.Perk perk : catalog().perks) {
            int tier = state.perkTier(perk.id);
            if (tier > 0) ownedTotal++;
            tiersTotal += tier;
            maxTiersTotal += perk.maxTier();
        }
        // Purse owns the money totals (exact, difficulty-scaled);
        // tabs own per-category progress, legend owns click help.
        inv.setItem(HEADER_SLOT, icon(Material.BEACON,
                settings().purseName,
                "&7Balance: &6" + CoinMath.format(balance) + " Coins",
                "&7Perks owned: &a" + ownedTotal + "&7/&f"
                        + catalog().perks.size()
                        + " &f· &7Tiers: &a" + tiersTotal + "&7/&f"
                        + maxTiersTotal,
                "&7To max all: &6"
                        + CoinMath.format(service.perksRemainingCost(player))
                        + " Coins"));

        // Perk grid.
        List<ShopCatalog.Perk> perks = catalog().perksInCategory(selected);
        if (perks.size() > GRID_CAPACITY) {
            plugin.getLogger().warning("Perk category " + selected
                    + " has " + perks.size() + " perks; only the first "
                    + GRID_CAPACITY + " fit the perks GUI.");
        }
        int[] slots = perkSlots(perks.size());
        for (int i = 0; i < slots.length; i++) {
            inv.setItem(slots[i],
                    perkIcon(state, perks.get(i), balance));
        }
        if (perks.isEmpty()) {
            inv.setItem(22, icon(Material.PAPER, "&c&lNo Perks",
                    "&c✖ No perks here"));
        }

        // Tab + purse already show progress and money; this book
        // is click help + the two global rules (no repeats).
        inv.setItem(SUMMARY_SLOT, icon(Material.BOOK,
                "&e&lLegend",
                "&eLeft-click: &7buy or upgrade",
                "&eRight-click: &7turn on or off",
                "&7Prices scale with difficulty",
                "&7Same effect: highest level only"));

        // Back 45 to the menu + Close barrier 53.
        List<String> backLore = new ArrayList<String>();
        for (String line : settings().backLore) backLore.add(line);
        inv.setItem(BACK_SLOT, icon(Material.ARROW,
                settings().backName.replace("{destination}", "Menu"),
                backLore.toArray(new String[0])));
        inv.setItem(CLOSE_SLOT, icon(Material.BARRIER, "&c\u2716 Close",
                "&e\u25b6 Click to close"));

        player.openInventory(inv);
        service.playSound(player, "click");
    }

    private List<String> categoriesPresent() {
        List<String> out = new ArrayList<String>();
        for (String category : PerkDefaults.CATEGORIES) {
            if (!catalog().perksInCategory(category).isEmpty()) {
                out.add(category);
            }
        }
        return out;
    }

    private ItemStack perkIcon(ShopStore.State state,
                               ShopCatalog.Perk perk, long balance) {
        int tier = state.perkTier(perk.id);
        boolean on = tier > 0 && !state.perksOff.contains(perk.id);
        long secondWindLeft = 0L;
        if (tier > 0 && perk.id.equals("second_wind")) {
            long[] cooldowns = settings().secondWindCooldownMinutes;
            long cooldown = cooldowns[Math.min(tier, cooldowns.length) - 1];
            secondWindLeft = PerkMath.cooldownLeftMs(state.secondWindLast,
                    System.currentTimeMillis(), cooldown);
        }
        List<String> lore = loreLines(perk, tier, on, balance,
                secondWindLeft);
        ItemStack stack = icon(perk.icon, titleLine(perk, tier),
                lore.toArray(new String[0]));
        stack.setAmount(perkIconCount(tier));
        if (on) glow(stack);
        return stack;
    }

    // ---------- display helpers ----------
    private ItemStack icon(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material == null
                || !material.isItem() ? Material.PAPER : material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(ShopText.color(name));
            List<String> lines = new ArrayList<String>();
            for (String line : ShopText.wrapLore(
                    java.util.Arrays.asList(lore), 32)) {
                lines.add(ShopText.color(line));
            }
            meta.setLore(io.github.ik4w4.lotus.core.util.Text
                    .compactLore(lines));
            meta.addItemFlags(ShopGuiStyle.displayFlags());
            stack.setItemMeta(meta);
        }
        return stack;
    }

    /** Enchant glint with the enchant line hidden by display flags. */
    private void glow(ItemStack stack) {
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return;
        Enchantment glint = null;
        for (String name : new String[]{"UNBREAKING", "DURABILITY"}) {
            try {
                glint = Enchantment.getByName(name);
            } catch (Exception ignored) { }
            if (glint != null) break;
        }
        if (glint == null && Enchantment.values().length > 0) {
            glint = Enchantment.values()[0];
        }
        if (glint != null) {
            meta.addEnchant(glint, 1, true);
            meta.addItemFlags(ShopGuiStyle.displayFlags());
            stack.setItemMeta(meta);
        }
    }

    private void fill(Inventory inv) {
        // Config-driven like every other shop GUI: border/checker
        // (uniform gray inner)/corner from gui.filler.*. The pure
        // fillerMaterial() names above are the shipped defaults.
        ItemStack border = icon(settings().fillerBorder,
                settings().fillerName);
        ItemStack inner = icon(settings().fillerChecker,
                settings().fillerName);
        ItemStack corner = icon(settings().fillerCorner,
                settings().fillerName);
        for (int i = 0; i < SIZE; i++) {
            String kind = fillerMaterial(i);
            inv.setItem(i, kind.startsWith("PURPLE") ? corner
                    : kind.startsWith("GRAY") ? inner : border);
        }
    }

    /** Reload/disable: close open perk GUIs, stale clicks die. */
    public void closeAll() {
        generation++;
        for (Player player : Bukkit.getOnlinePlayers()) {
            Inventory top = player.getOpenInventory().getTopInventory();
            if (top != null && top.getHolder() instanceof Holder) {
                player.closeInventory();
            }
        }
    }

    // ---------- clicks ----------
    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder)) return;
        Holder holder = (Holder) event.getInventory().getHolder();
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player player = (Player) event.getWhoClicked();
        if (!player.hasPermission("lotus.shop.use")
                || holder.generation != generation
                || !player.getUniqueId().equals(holder.owner)) {
            player.closeInventory();
            return;
        }
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= SIZE) return;
        ClickType click = event.getClick();
        boolean right = click == ClickType.RIGHT
                || click == ClickType.SHIFT_RIGHT;
        boolean shift = click == ClickType.SHIFT_LEFT
                || click == ClickType.SHIFT_RIGHT;
        if (click != ClickType.LEFT && !right && !shift) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;

        int tab = tabIndexAt(slot);
        if (tab >= 0) {
            String cat = PerkDefaults.CATEGORIES[tab];
            if (catalog().perksInCategory(cat).isEmpty()
                    || cat.equals(holder.category)) return;
            service.playSound(player, "click");
            open(player, cat, holder.fromMenu);
            return;
        }
        if (slot == BACK_SLOT) {
            service.playSound(player, "click");
            backAction.back(player);
            return;
        }
        if (slot == CLOSE_SLOT) {
            service.playSound(player, "click");
            player.closeInventory();
            return;
        }
        List<ShopCatalog.Perk> perks =
                catalog().perksInCategory(holder.category);
        int[] slots = perkSlots(perks.size());
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] == slot) {
                service.clickPerk(player, perks.get(i), right || shift);
                if (player.isOnline()) {
                    open(player, holder.category, holder.fromMenu);
                }
                return;
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }
}
