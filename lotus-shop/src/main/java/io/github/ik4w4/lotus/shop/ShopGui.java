package io.github.ik4w4.lotus.shop;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;
import org.yaml.snakeyaml.external.biz.base64Coder.Base64Coder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * All LotusShop GUIs. Holder carries page state + config generation
 * + the opened-from-menu flag. Navigation (docs/GUI-STANDARD.md):
 * every navigable GUI is 54 slots, Back arrow 45 to the parent GUI
 * (top-level pages: the /lotus menu, direct opens included),
 * Close barrier 53 (never an arrow). Legend book 49 on shop
 * pages. Backpack storage is the one exception.
 * Click policy: every click/drag in a shop/perks GUI is
 * cancelled (shift, number-key, hotbar-swap, double-click collect, drag);
 * only plain left/right clicks act. Backpack storage slots are the one
 * exception, minus collect/clone actions that could pull locked-row icons.
 */
public final class ShopGui implements Listener {
    static final class Holder implements InventoryHolder {
        String page; int category = -1; int item = -1; int slots = 0;
        boolean fromMenu;
        /** Backpack only: Back returns to the shop hub (opened from
         *  there) instead of the menu; same rule as the mod history. */
        boolean backToShop;
        int generation = 0; UUID owner;
        SellSession sellSession;
        /** Sell-confirm page: the sell box holder it confirms. */
        Holder sellBox;
        /** True while swapping sell box <-> confirm page, so the
         *  close event of the page being left does not return the
         *  box contents mid-transition. */
        boolean sellTransition;
        /** Slots whose stored data failed to deserialize: kept verbatim. */
        final Map<Integer, String> preserved = new HashMap<Integer, String>();
        Inventory inventory;
        public Inventory getInventory() { return inventory; }
    }

    private final LotusShopPlugin plugin;
    private final ShopService service;
    private final PerkGui perkGui;
    private int generation = 0;
    private final Map<UUID, Holder> openBackpacks = new HashMap<UUID, Holder>();
    private final Map<UUID, Holder> openSellBoxes = new HashMap<UUID, Holder>();

    public ShopGui(LotusShopPlugin plugin, ShopService service) {
        this.plugin = plugin;
        this.service = service;
        // Perks is a top-level GUI (menu card / command; no shop
        // page links to it), so its Back goes to the menu.
        this.perkGui = new PerkGui(plugin, service,
                new PerkGui.BackAction() {
                    public void back(Player player) {
                        LotusRouter.openMenu(player);
                    }
                });
    }

    /** Perks GUI (own listener; register alongside this one). */
    public PerkGui perkGui() { return perkGui; }

    private ShopCatalog catalog() { return service.catalog(); }
    private ShopConfig settings() { return service.settings(); }
    private double discount(Player p) {
        return service.totalDiscountPercent(p);
    }

    /** Granular per-command node (default true), checked at GUI
     *  entry too so hub cards cannot bypass a revoked node. */
    private boolean granular(Player player, String node) {
        if (player.hasPermission(node)) return true;
        service.send(player, "no-permission");
        playError(player);
        return false;
    }

    /**
     * The one builder for every GUI display item (categories, shop
     * items, quantities, perks, backpack locked/unlock,
     * filler, purse, back). Vanilla tooltip sections are hidden so a
     * sword/pickaxe/chestplate icon never shows "When in Main Hand /
     * Attack Damage" under the custom lore. Display copy only: items
     * given on buy are fresh stacks from ShopService and keep
     * their normal attributes.
     */
    private ItemStack icon(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material == null
                || !material.isItem() ? Material.STONE : material);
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

    private String[] loreLines(List<String> template, String... pairs) {
        List<String> out = new ArrayList<String>();
        for (String line : template) out.add(ShopText.apply(line, pairs));
        return out.toArray(new String[0]);
    }

    /**
     * Global frame (docs/GUI-STANDARD.md): every slot filled, black
     * border, uniform dark-gray inner fill, purple corners only, so
     * no sparse empty (brown) slots show between the icons. Content
     * icons are set after this and overwrite their inner slots.
     * Not used by the backpack: its storage slots are real items.
     */
    private void fill(Inventory inv) {
        ItemStack border = icon(settings().fillerBorder, settings().fillerName);
        ItemStack checker = icon(settings().fillerChecker, settings().fillerName);
        ItemStack corner = icon(settings().fillerCorner, settings().fillerName);
        int size = inv.getSize();
        for (int i = 0; i < size; i++) {
            switch (ShopGuiStyle.fillerKind(i, size)) {
                case CORNER: inv.setItem(i, corner); break;
                case CHECKER:
                case INNER: inv.setItem(i, checker); break;
                default: inv.setItem(i, border); break; // BORDER
            }
        }
    }

    private Inventory create(Holder holder, Player owner, int size, String title) {
        holder.generation = generation;
        holder.owner = owner.getUniqueId();
        holder.inventory = Bukkit.createInventory(holder, size, ShopText.color(title));
        return holder.inventory;
    }

    private void sound(Player p) { service.playSound(p, "click"); }

    /** Back arrow (slot 45), labelled with its destination. */
    private ItemStack backIcon(String destination) {
        return icon(Material.ARROW,
                settings().backName.replace("{destination}", destination),
                loreLines(settings().backLore));
    }

    /** Close barrier (slot 53), same on every GUI. */
    private ItemStack closeIcon() {
        return icon(Material.BARRIER, "&c\u2716 Close",
                loreLines(java.util.Collections.singletonList(
                        "&e\u25b6 Click to close")));
    }

    /** Place Back 45 + Close 53 (overwrites the purple corners). */
    private void nav(Inventory inv, String backDestination) {
        inv.setItem(LotusRouter.BACK_SLOT, backIcon(backDestination));
        inv.setItem(LotusRouter.CLOSE_SLOT, closeIcon());
    }

    /** Bottom nav row filler (45-53) before Back/Close placed. */
    private void fillNavRow(Inventory inv) {
        ItemStack border = icon(settings().fillerBorder, "&8",
                loreLines(java.util.Collections.<String>emptyList()));
        for (int i = 45; i < 54; i++) inv.setItem(i, border);
    }

    /** Legend book (slot 49), labelled, click semantics plain. */
    private void legend(Inventory inv, String... lore) {
        inv.setItem(49, icon(Material.BOOK, "&e&lLegend", lore));
    }

    // ---------- shop ----------
    private int[] categorySlots(int count) {
        int n = Math.min(count, 7);
        int start = 19 + (7 - n) / 2;
        int[] slots = new int[n];
        for (int i = 0; i < n; i++) slots[i] = start + i;
        return slots;
    }

    public void openShop(Player player) {
        openShop(player, LotusRouter.consumeMenuOrigin(player));
    }

    private void openShop(Player player, boolean fromMenu) {
        if (!service.gate(player, "shop")) return;
        Holder holder = new Holder();
        holder.page = "shop-main"; holder.fromMenu = fromMenu;
        Inventory inv = create(holder, player, 54, settings().title("shop",
                "&d&l✦ LOTUS SHOP ✦"));
        fill(inv);
        List<ShopCatalog.Category> cats = catalog().categories;
        if (cats.size() > 7) {
            plugin.getLogger().warning("Shop has " + cats.size()
                    + " categories; only the first 7 fit the main GUI.");
        }
        int[] slots = categorySlots(cats.size());
        for (int i = 0; i < slots.length; i++) {
            ShopCatalog.Category cat = cats.get(i);
            List<String> lore = cat.lore.isEmpty() ? settings().categoryLore
                    : cat.lore;
            inv.setItem(slots[i], icon(cat.icon, cat.name, loreLines(lore,
                    "count", String.valueOf(cat.items.size()),
                    "amount", String.valueOf(cat.items.size()),
                    "category", ShopText.strip(ShopText.color(cat.name)),
                    "player", player.getName())));
        }
        long balance = LotusCoreApi.get().economy().getBalance(player.getUniqueId());
        // Header slot 4 = purse; categories row 2; Back 45,
        // Legend 49, Close 53.
        inv.setItem(4, icon(Material.GOLD_INGOT, settings().purseName,
                loreLines(settings().purseLore,
                        "coins", CoinMath.format(balance),
                        "balance", CoinMath.format(balance),
                        "discount", trim(discount(player)),
                        "player", player.getName())));
        // Hub cards: Sell 38, Perks 40, Backpack 42.
        inv.setItem(38, icon(Material.HOPPER, "&a&lSell",
                "&7Sell loot for Coins",
                "&7Sell All keeps your gear",
                "&e\u25b6 Click to open the Sell box"));
        int ownedPerks = 0;
        for (ShopCatalog.Perk perk : catalog().perks) {
            if (service.perkTier(player.getUniqueId(), perk.id) > 0) {
                ownedPerks++;
            }
        }
        inv.setItem(40, icon(Material.NETHER_STAR, "&d&lPerks",
                "&7Owned: &f" + ownedPerks + "/" + catalog().perks.size()
                        + " &7perks",
                "&7Permanent tiered upgrades",
                "&e\u25b6 Click to buy or toggle"));
        Material bundle = Material.matchMaterial("BUNDLE");
        int bpSlots = ShopValidate.snapBackpackSlots(
                service.store().state(player.getUniqueId()).backpackSlots);
        inv.setItem(42, icon(bundle == null ? Material.CHEST : bundle,
                "&6&lBackpack",
                "&7" + service.store().backpackItems(
                        player.getUniqueId()).size()
                        + "/" + bpSlots + " slots used",
                "&e\u25b6 Click to open storage"));
        // Cards carry their own click lines; legend owns the
        // one global pricing rule.
        legend(inv, "&7Prices already include",
                "&7your discount");
        nav(inv, "Menu");
        player.openInventory(inv);
        sound(player);
    }

    private void openCategory(Player player, int catIndex,
                              boolean fromMenu) {
        if (catIndex < 0 || catIndex >= catalog().categories.size()) return;
        ShopCatalog.Category cat = catalog().categories.get(catIndex);
        Holder holder = new Holder();
        holder.page = "shop-cat"; holder.fromMenu = fromMenu;
        holder.category = catIndex;
        String title = ShopText.apply(settings().title("category", "{category}"),
                "category", cat.name, "player", player.getName());
        Inventory inv = create(holder, player, 54, title);
        fill(inv);
        long balance = LotusCoreApi.get().economy()
                .getBalance(player.getUniqueId());
        inv.setItem(4, icon(cat.icon, cat.name,
                "&7" + cat.items.size() + " items",
                "&7Balance: &6" + CoinMath.format(balance)
                        + " Coins"
                        + (discount(player) > 0
                                ? " &f· &a" + trim(discount(player))
                                        + "% &7off"
                                : "")));
        int slot = 10;
        int shown = 0;
        for (ShopCatalog.Item item : cat.items) {
            if (slot % 9 == 8) slot += 2;
            if (slot >= 45) break;
            // Effective unit price (difficulty-scaled), then discount.
            long effective = service.effectiveBuyPrice(item);
            long price = ShopMath.discountedPrice(effective, 1, discount(player));
            // Compact card, max 8: description, up to 3 config
            // lore lines, price one line (was/discount inline),
            // one click hint, blank, rarity footer.
            List<String> lore = new ArrayList<String>();
            if (!item.desc.isEmpty()) lore.add("&7" + item.desc);
            int extra = 0;
            for (String line : item.lore) {
                if (extra++ >= 3) break;
                lore.add(ShopText.apply(line,
                        "item", ShopService.pretty(item.material.name()),
                        "price", CoinMath.format(price),
                        "amount", "1", "player", player.getName()));
            }
            lore.add("&7Price" + (item.multi ? " each" : "") + ": &6"
                    + CoinMath.format(price) + " Coins"
                    + (discount(player) > 0
                            ? " &7(was " + CoinMath.format(effective)
                                    + ")"
                            : ""));
            if (item.xp > 0) {
                lore.add("&7Experience: &a+"
                        + CoinMath.format(item.xp)
                        + " &f· &7never sells");
            } else {
                long sellCents = service.sellBaseCents(item.material);
                // Base value only: payout scales with difficulty
                // and Coin Boost, capped at the safe price.
                lore.add(sellCents > 0
                        ? "&7Sells for about &6"
                                + SellPricing.formatCents(sellCents)
                                + " Coins"
                        : "&7Never sells");
            }
            if (item.multi) {
                lore.add("&e▶ Left-click: buy 1");
                lore.add("&e▶ Right-click: choose amount");
            } else {
                lore.add("&e▶ Click to buy");
            }
            lore.add("");
            lore.add(rarityLine(item.rarity, cat));
            String display = item.name.isEmpty()
                    ? rarityColor(item.rarity) + "&l"
                            + ShopService.pretty(item.material.name())
                    : item.name;
            inv.setItem(slot, icon(item.material, display,
                    lore.toArray(new String[0])));
            slot++;
            shown++;
        }
        if (shown < cat.items.size()) {
            plugin.getLogger().warning("Category " + cat.key + " has "
                    + cat.items.size() + " items; only " + shown
                    + " fit one GUI page.");
        }
        // Cards carry click lines + rarity; legend owns the
        // sell-value caveat.
        legend(inv, "&7Sell value is before",
                "&7difficulty and Coin Boost");
        nav(inv, "Shop");
        player.openInventory(inv);
        sound(player);
    }

    private void openQuantity(Player player, int catIndex, int itemIndex,
                              boolean fromMenu) {
        if (catIndex < 0 || catIndex >= catalog().categories.size()) return;
        ShopCatalog.Category cat = catalog().categories.get(catIndex);
        if (itemIndex < 0 || itemIndex >= cat.items.size()) return;
        ShopCatalog.Item item = cat.items.get(itemIndex);
        Holder holder = new Holder();
        holder.page = "shop-qty"; holder.fromMenu = fromMenu;
        holder.category = catIndex;
        holder.item = itemIndex;
        String title = ShopText.apply(settings().title("quantity", "&5&lBuy {item}"),
                "item", item.name.isEmpty()
                        ? ShopService.pretty(item.material.name())
                        : ShopText.strip(ShopText.color(item.name)),
                "player", player.getName());
        Inventory inv = create(holder, player, 54, title);
        fill(inv);
        inv.setItem(4, icon(item.material,
                item.name.isEmpty()
                        ? rarityColor(item.rarity) + "&l"
                                + ShopService.pretty(item.material.name())
                        : item.name,
                item.desc.isEmpty() ? "&7Pick an amount"
                        : "&7" + item.desc,
                "&7Price each: &6" + CoinMath.format(
                        service.buyTotal(item, 1, discount(player)))
                        + " Coins",
                "",
                rarityLine(item.rarity, cat)));
        long balance = LotusCoreApi.get().economy()
                .getBalance(player.getUniqueId());
        List<Integer> quantities = settings().quantities;
        int start = 19 + (7 - Math.min(7, quantities.size())) / 2;
        for (int i = 0; i < quantities.size() && i < 7; i++) {
            int qty = quantities.get(i).intValue();
            long total = service.buyTotal(item, qty, discount(player));
            List<String> lore = new ArrayList<String>(
                    java.util.Arrays.asList(loreLines(
                            settings().quantityLore,
                            "price", CoinMath.format(total),
                            "amount", String.valueOf(qty),
                            "item", ShopService.pretty(item.material.name()),
                            "player", player.getName())));
            lore.add(balance >= total
                    ? "&7Balance after: &6"
                            + CoinMath.format(balance - total)
                            + " Coins"
                    : "&c✖ Need " + CoinMath.format(total - balance)
                            + " more Coins");
            lore.add("");
            lore.add(rarityLine(item.rarity, cat));
            ItemStack stack = icon(item.material,
                    rarityColor(item.rarity) + "&lBuy x" + qty,
                    lore.toArray(new String[0]));
            // Count 1 standard: quantity is in the name/lore.
            inv.setItem(start + i, stack);
        }
        legend(inv, "&7Balance after shows",
                "&7exactly what is left");
        nav(inv, ShopText.strip(ShopText.color(cat.name)));
        player.openInventory(inv);
        sound(player);
    }

    private int quantityAtSlot(int slot) {
        List<Integer> quantities = settings().quantities;
        int start = 19 + (7 - Math.min(7, quantities.size())) / 2;
        int index = slot - start;
        if (index < 0 || index >= quantities.size() || index >= 7) return -1;
        return quantities.get(index).intValue();
    }


    // ---------- perks ----------
    /** Perks: 6-row tabbed GUI in PerkGui (category tabs + grid). */
    public void openPerks(Player player) {
        if (!granular(player, "lotus.shop.perks")) return;
        perkGui.open(player);
    }


    // ---------- sell box ----------
    /**
     * /lotus sell box: 21 slots (rows 1-3, cols 1-7), live total,
     * Confirm Sell / Cancel. Dupe/loss policy:
     * - Box contents are journaled to SQLite (sync) after every
     *   change; a crash/restart returns them on next join, unsold.
     * - Confirm and return are single-claim transitions
     *   (SellSession): double-click, close-after-confirm, quit and
     *   death races can neither pay twice nor return sold items.
     * - Confirm clears the box + journal (sync) BEFORE paying; a
     *   payment failure returns every item.
     * - Cancel/close/quit/reload return everything (overflow drops);
     *   death returns to inventory (keepInventory) or the drop list.
     * - Shift-clicks are manual transfers (vanilla shift could land
     *   items on filler/button slots); drags touching filler or
     *   buttons, collect-to-cursor and clone are cancelled.
     * Unsellable stacks (unpriced, shop-bought, enchanted/renamed,
     * crate keys, owned by LotusChance) are listed red in the info lore and returned on
     * confirm with a chat line. Payout is ShopService.sellQuote:
     * difficulty coins multiplier + Coin Boost, safe-capped.
     */
    static final int[] SELL_BOX_SLOTS = {
            10, 11, 12, 13, 14, 15, 16,
            19, 20, 21, 22, 23, 24, 25,
            28, 29, 30, 31, 32, 33, 34};
    // Bottom row: Back 45, Legend 49, Confirm 51, Close 53.
    // No Cancel: Back/Close return box contents (one exit each).
    static final int SELL_INFO_SLOT = 49;
    static final int SELL_BACK_SLOT = LotusRouter.BACK_SLOT;
    static final int SELL_CONFIRM_SLOT = 51;
    static final int SELL_CLOSE_SLOT = LotusRouter.CLOSE_SLOT;

    private static boolean isSellBoxSlot(int slot) {
        for (int box : SELL_BOX_SLOTS) if (box == slot) return true;
        return false;
    }

    public void openSell(Player player) {
        openSell(player, LotusRouter.consumeMenuOrigin(player));
    }

    private void openSell(Player player, boolean fromMenu) {
        if (!service.gate(player, "sellall")) return;
        if (!granular(player, "lotus.shop.sell")) return;
        Holder open = openSellBoxes.get(player.getUniqueId());
        if (open != null && open.sellSession != null
                && open.sellSession.isOpen()) {
            if (player.getOpenInventory().getTopInventory().getHolder()
                    == open) return;
            // Stale open box (close event missed): return its items
            // before a new box can overwrite the journal.
            settleSellReturn(player, open, false);
        }
        service.returnSellJournal(player);
        Holder holder = new Holder();
        holder.page = "sell"; holder.fromMenu = fromMenu;
        holder.sellSession = new SellSession();
        Inventory inv = create(holder, player, 54,
                settings().title("sell", "&d&l✦ SELL ✦"));
        fill(inv);
        inv.setItem(4, icon(Material.HOPPER, settings().sellInfoName,
                "&7Drop items in to sell",
                "&eShift-click or drag &7to move stacks",
                "&7Unsellable items come back"));
        for (int slot : SELL_BOX_SLOTS) inv.setItem(slot, null);
        // Legend slot 49 = live quote (refreshSellIcons owns it;
        // no static copy duplicating the header).
        refreshSellIcons(player, holder);
        inv.setItem(SELL_BACK_SLOT, icon(Material.ARROW,
                settings().backName.replace("{destination}", "Menu"),
                loreLines(settings().backLore)));
        inv.setItem(SELL_CLOSE_SLOT, icon(Material.BARRIER,
                "&c\u2716 Close",
                "&e▶ Click to close"));
        player.openInventory(inv);
        openSellBoxes.put(player.getUniqueId(), holder);
        sound(player);
    }

    private List<ItemStack> sellBoxContents(Holder holder) {
        List<ItemStack> stacks = new ArrayList<ItemStack>();
        for (int slot : SELL_BOX_SLOTS) {
            ItemStack stack = holder.inventory.getItem(slot);
            if (stack != null && stack.getType() != Material.AIR) {
                stacks.add(stack);
            }
        }
        return stacks;
    }

    /** Live total + unsellable highlight, rebuilt from the box. */
    private void refreshSellIcons(Player player, Holder holder) {
        List<ItemStack> stacks = sellBoxContents(holder);
        ShopService.SellQuote quote = service.sellQuote(player, stacks);
        List<String> lore = new ArrayList<String>();
        lore.add("&7Items that sell: &f" + quote.sellableCount);
        // Payout lives on Confirm only (no duplicate summary);
        // legend explains what changes it, in plain words.
        if (ShopDifficulty.coins() != 1.0) {
            lore.add("&7Difficulty pays &6x"
                    + trim(ShopDifficulty.coins()) + " &7Coins");
        }
        if (service.coinBoostPercent(player) > 0) {
            lore.add("&7Coin Boost: &a+"
                    + trim(service.coinBoostPercent(player)) + "%");
        }
        if (quote.capped) {
            lore.add("&7Capped at the safe price");
        }
        lore.add("&7Back or Close returns everything");
        holder.inventory.setItem(SELL_INFO_SLOT, icon(Material.BOOK,
                "&e&lLegend", lore.toArray(new String[0])));
        List<String> confirmLore = new ArrayList<String>();
        confirmLore.add("&7Sell &f" + quote.sellableCount
                + " &7items for &6&l+" + CoinMath.format(quote.payout)
                + " Coins");
        confirmLore.add(quote.sellableCount > 0
                ? "&e▶ Click to review" : "&c✖ Box is empty");
        holder.inventory.setItem(SELL_CONFIRM_SLOT, icon(Material.EMERALD,
                settings().sellConfirmName,
                confirmLore.toArray(new String[0])));
    }

    /** Journal box contents (sync) so a restart returns them unsold. */
    private void journalSellBox(Player player, Holder holder) {
        StringBuilder sb = new StringBuilder();
        for (ItemStack stack : sellBoxContents(holder)) {
            String data = serialize(stack);
            if (data == null) {
                plugin.getLogger().warning("Sell journal serialize failed "
                        + "for " + player.getName() + " ("
                        + stack.getType() + "); restart may lose it.");
                continue;
            }
            if (sb.length() > 0) sb.append(';');
            sb.append(data.replaceAll("\\s", ""));
        }
        ShopStore.State state = service.store().state(player.getUniqueId());
        state.sellJournal = sb.toString();
        service.store().saveStateSync(player.getUniqueId());
    }

    private void scheduleSellRefresh(final Player player,
                                     final Holder holder) {
        if (holder.sellSession == null
                || !holder.sellSession.markRefreshScheduled()) return;
        Bukkit.getScheduler().runTask(plugin, new Runnable() {
            public void run() {
                holder.sellSession.refreshDone();
                if (!holder.sellSession.isOpen() || !player.isOnline()) {
                    return;
                }
                if (openSellBoxes.get(player.getUniqueId()) != holder) {
                    return;
                }
                refreshSellIcons(player, holder);
                journalSellBox(player, holder);
            }
        });
    }

    /**
     * Terminal return: claim once, clear box + journal (sync), give
     * everything back. Overflow drops at the feet, never deletes.
     */
    private boolean settleSellReturn(Player player, Holder holder,
                                     boolean announce) {
        if (holder.sellSession == null
                || !holder.sellSession.tryReturn()) return false;
        List<ItemStack> stacks = sellBoxContents(holder);
        for (int slot : SELL_BOX_SLOTS) holder.inventory.setItem(slot, null);
        ShopStore.State state = service.store().state(player.getUniqueId());
        state.sellJournal = "";
        service.store().saveStateSync(player.getUniqueId());
        openSellBoxes.remove(player.getUniqueId());
        for (ItemStack stack : stacks) service.giveStack(player, stack);
        if (announce && !stacks.isEmpty()) {
            service.send(player, "sell-returned");
        }
        return true;
    }

    /**
     * Terminal confirm: claim once, clear box + journal (sync) BEFORE
     * paying, pay exactly the quoted total once, return unsellable.
     * Payment failure returns every item, sellable included.
     */
    private void confirmSell(Player player, Holder holder) {
        if (holder.sellSession == null
                || !holder.sellSession.tryConfirm()) return;
        List<ItemStack> stacks = sellBoxContents(holder);
        ShopService.SellQuote quote = service.sellQuote(player, stacks);
        for (int slot : SELL_BOX_SLOTS) holder.inventory.setItem(slot, null);
        ShopStore.State state = service.store().state(player.getUniqueId());
        state.sellJournal = "";
        service.store().saveStateSync(player.getUniqueId());
        openSellBoxes.remove(player.getUniqueId());
        if (service.purseCannotFit(player, quote.payout)) {
            for (ItemStack stack : stacks) service.giveStack(player, stack);
            service.send(player, "purse-full");
            playError(player);
            player.closeInventory();
            return;
        }
        if (quote.sellableCount == 0 || quote.payout <= 0) {
            for (ItemStack stack : stacks) service.giveStack(player, stack);
            service.send(player, "sell-empty");
            playError(player);
            player.closeInventory();
            return;
        }
        long balanceBefore = LotusCoreApi.get().economy()
                .getBalance(player.getUniqueId());
        io.github.ik4w4.lotus.core.economy.CoinMath.Result result =
                LotusCoreApi.get().economy().addCoinsSync(
                        player.getUniqueId(), quote.payout, "sell-gui");
        if (result != io.github.ik4w4.lotus.core.economy.CoinMath.Result.OK) {
            plugin.getLogger().severe("Sell GUI payment failed for "
                    + player.getName() + ": " + result
                    + "; all items returned.");
            for (ItemStack stack : stacks) service.giveStack(player, stack);
            player.closeInventory();
            return;
        }
        for (ItemStack stack : quote.unsellable) {
            service.giveStack(player, stack);
        }
        service.playSound(player, "sell");
        long landed = LotusCoreApi.get().economy()
                .getBalance(player.getUniqueId()) - balanceBefore;
        // Held rapid buy/sell lines first: chat stays chronological.
        service.flushTradeAgg(player);
        service.send(player, "sell-gui-sold",
                "count", String.valueOf(quote.sellableCount),
                "amount", String.valueOf(quote.sellableCount),
                "total", CoinMath.format(landed),
                "price", CoinMath.format(landed), "item", "");
        if (!quote.unsellable.isEmpty()) {
            service.send(player, "sell-unsellable",
                    "items", quote.unsellableSummary(),
                    "item", quote.unsellableSummary(),
                    "count", String.valueOf(quote.unsellableCount),
                    "amount", String.valueOf(quote.unsellableCount),
                    "reasons", quote.unsellableSummary(),
                    "price", "0");
        }
        player.closeInventory();
    }


    // Sell-confirm page slots (mod layout): Confirm 20, summary
    // 22, Cancel 24, header 4, purse 49, Back 45, Close 53.
    static final int SELL_PAGE_CONFIRM_SLOT = 22;

    /**
     * Confirm page between the sell box and payment (mod step):
     * total + count, Confirm pays exactly once via confirmSell,
     * Cancel/Back return to the box with items untouched, Close
     * (barrier or Esc) returns every item. The box session is the
     * single claim, so no path can pay twice or dupe.
     */
    private void openSellConfirm(Player player, Holder box) {
        ShopService.SellQuote quote =
                service.sellQuote(player, sellBoxContents(box));
        if (quote.sellableCount == 0 || quote.payout <= 0) {
            // Nothing to confirm: terminal path returns unsellable
            // (or the empty box) with its chat line, as before.
            confirmSell(player, box);
            return;
        }
        Holder holder = new Holder();
        holder.page = "sell-confirm"; holder.fromMenu = box.fromMenu;
        holder.sellBox = box;
        Inventory inv = create(holder, player, 54,
                settings().title("sell", "&d&l✦ SELL ✦"));
        fill(inv);
        // Header owns no numbers: Confirm 22 owns count + payout.
        inv.setItem(4, icon(Material.HOPPER, settings().sellInfoName,
                "&7Check the sale, then confirm",
                "&7or go back to keep your items"));
        inv.setItem(22,
                icon(Material.LIME_STAINED_GLASS_PANE,
                        settings().sellConfirmName,
                        "&7Sell &f" + quote.sellableCount
                                + " &7items for &6&l+"
                                + CoinMath.format(quote.payout)
                                + " Coins",
                        quote.unsellable.isEmpty()
                                ? "&7Everything in the box sells"
                                : "&cComes back: "
                                        + quote.unsellableSummary(),
                        "&e▶ Click to confirm the sale"));
        inv.setItem(49, icon(Material.BOOK, "&e&lLegend",
                "&7Back returns to the Sell box",
                "&7Close returns everything"));
        nav(inv, "Sell");
        box.sellTransition = true;
        player.openInventory(inv);
        box.sellTransition = false;
        sound(player);
    }

    /** Cancel/Back from the confirm page: box reopens untouched. */
    private void backToSellBox(Player player, Holder box) {
        if (box.sellSession == null || !box.sellSession.isOpen()) {
            player.closeInventory();
            return;
        }
        refreshSellIcons(player, box);
        box.sellTransition = true;
        player.openInventory(box.inventory);
        box.sellTransition = false;
        sound(player);
    }

    private void handleSellConfirmClick(InventoryClickEvent event,
                                        Holder holder, Player player,
                                        int slot) {
        event.setCancelled(true);
        if (event.getClick() != ClickType.LEFT
                && event.getClick() != ClickType.RIGHT) return;
        Holder box = holder.sellBox;
        if (box == null) { player.closeInventory(); return; }
        if (slot == SELL_PAGE_CONFIRM_SLOT) {
            sound(player);
            confirmSell(player, box);
        } else if (slot == LotusRouter.BACK_SLOT) {
            backToSellBox(player, box);
        } else if (slot == LotusRouter.CLOSE_SLOT) {
            sound(player);
            settleSellReturn(player, box, true);
            player.closeInventory();
        }
    }

    private void playError(Player player) { service.playSound(player, "error"); }

    /** Quit: return the box before the player data saves. */
    public void returnSellOnQuit(Player player) {
        Holder open = openSellBoxes.get(player.getUniqueId());
        if (open != null) settleSellReturn(player, open, false);
    }

    /**
     * Death: box items go to the inventory (keepInventory) or the
     * death drop list, never vanish with the GUI and never duplicate.
     */
    public void handleSellDeath(
            org.bukkit.event.entity.PlayerDeathEvent event) {
        Player player = event.getEntity();
        Holder open = openSellBoxes.get(player.getUniqueId());
        if (open == null || open.sellSession == null
                || !open.sellSession.tryReturn()) return;
        List<ItemStack> stacks = sellBoxContents(open);
        for (int slot : SELL_BOX_SLOTS) open.inventory.setItem(slot, null);
        ShopStore.State state = service.store().state(player.getUniqueId());
        state.sellJournal = "";
        service.store().saveStateSync(player.getUniqueId());
        openSellBoxes.remove(player.getUniqueId());
        for (ItemStack stack : stacks) {
            if (event.getKeepInventory()) service.giveStack(player, stack);
            else event.getDrops().add(stack);
        }
    }

    private void handleSellClick(InventoryClickEvent event, Holder holder,
                                 Player player, int slot) {
        ClickType click = event.getClick();
        // Collect/clone can pull filler/button icons: never.
        if (click == ClickType.DOUBLE_CLICK || click == ClickType.CREATIVE
                || event.getAction() == InventoryAction.COLLECT_TO_CURSOR
                || event.getAction() == InventoryAction.CLONE_STACK) {
            event.setCancelled(true);
            return;
        }
        boolean inTop = slot >= 0 && slot < holder.inventory.getSize();
        if (inTop && !isSellBoxSlot(slot)) {
            event.setCancelled(true);
            if (click != ClickType.LEFT && click != ClickType.RIGHT) return;
            if (slot == SELL_CONFIRM_SLOT) {
                sound(player);
                openSellConfirm(player, holder);
            } else if (slot == SELL_CLOSE_SLOT) {
                sound(player);
                settleSellReturn(player, holder, true);
                player.closeInventory();
            } else if (slot == SELL_BACK_SLOT) {
                sound(player);
                settleSellReturn(player, holder, true);
                LotusRouter.openMenu(player);
            }
            return;
        }
        if (click == ClickType.SHIFT_LEFT || click == ClickType.SHIFT_RIGHT) {
            // Manual transfer only: vanilla shift-move could land the
            // stack on a filler/button slot.
            event.setCancelled(true);
            shiftSellTransfer(event, holder, player, slot, inTop);
            refreshSellIcons(player, holder);
            journalSellBox(player, holder);
            return;
        }
        // Box slots + player inventory: vanilla moves (place, pickup,
        // number-key swap, offhand swap, drop key) are atomic; the
        // live total + journal refresh next tick.
        scheduleSellRefresh(player, holder);
    }

    private void shiftSellTransfer(InventoryClickEvent event, Holder holder,
                                   Player player, int slot, boolean inTop) {
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;
        if (inTop) {
            // Box -> player inventory, leftover stays in the box.
            ItemStack moving = clicked.clone();
            holder.inventory.setItem(slot, null);
            Map<Integer, ItemStack> leftover =
                    player.getInventory().addItem(moving);
            for (ItemStack rest : leftover.values()) {
                holder.inventory.setItem(slot, rest);
            }
        } else {
            // Player inventory -> box: merge similar, then empty slots.
            int left = clicked.getAmount();
            int max = Math.max(1, clicked.getType().getMaxStackSize());
            for (int box : SELL_BOX_SLOTS) {
                if (left <= 0) break;
                ItemStack existing = holder.inventory.getItem(box);
                if (existing != null && existing.isSimilar(clicked)
                        && existing.getAmount() < max) {
                    int move = Math.min(left, max - existing.getAmount());
                    existing.setAmount(existing.getAmount() + move);
                    left -= move;
                }
            }
            for (int box : SELL_BOX_SLOTS) {
                if (left <= 0) break;
                ItemStack existing = holder.inventory.getItem(box);
                if (existing == null || existing.getType() == Material.AIR) {
                    ItemStack placed = clicked.clone();
                    placed.setAmount(Math.min(left, max));
                    holder.inventory.setItem(box, placed);
                    left -= placed.getAmount();
                }
            }
            if (left <= 0) {
                event.getClickedInventory().setItem(event.getSlot(), null);
            } else if (left < clicked.getAmount()) {
                ItemStack remaining = clicked.clone();
                remaining.setAmount(left);
                event.getClickedInventory().setItem(event.getSlot(), remaining);
            }
        }
    }

    // ---------- backpack ----------
    public void openBackpack(Player player) {
        openBackpack(player, false, false);
    }

    private void openBackpack(Player player, boolean backToShop,
                              boolean fromMenu) {
        // Back 45 / Close 53 in the nav row below storage (54-slot
        // GUI, storage slots untouched). Consume the origin token
        // so it cannot leak into the next GUI opened.
        LotusRouter.consumeMenuOrigin(player);
        if (!service.gate(player, "backpack")) return;
        if (!granular(player, "lotus.shop.backpack")) return;
        Holder open = openBackpacks.get(player.getUniqueId());
        if (open != null) {
            // Already open: save first so reopening can never resurrect
            // items moved out of the live GUI (stale-store dupe).
            saveBackpack(player, open, true);
            if (player.getOpenInventory().getTopInventory().getHolder() == open) {
                return;
            }
            openBackpacks.remove(player.getUniqueId());
        }
        openBackpackFresh(player, backToShop, fromMenu);
    }

    private void openBackpackFresh(Player player, boolean backToShop,
                                   boolean fromMenu) {
        ShopStore.State state = service.store().state(player.getUniqueId());
        int slots = ShopValidate.snapBackpackSlots(state.backpackSlots);
        state.backpackSlots = slots;
        int next = service.nextBackpackSlots(player);
        int size = 54; // storage + locked/filler rows + nav row
        Holder holder = new Holder();
        holder.page = "backpack";
        holder.slots = slots;
        holder.backToShop = backToShop;
        holder.fromMenu = fromMenu;
        String title = ShopText.apply(
                settings().title("backpack", "&d&l✦ BACKPACK ✦ &7{slots} slots"),
                "slots", String.valueOf(slots),
                "amount", String.valueOf(slots),
                "player", player.getName());
        Inventory inv = create(holder, player, size, title);
        Map<Integer, String> items =
                service.store().backpackItems(player.getUniqueId());
        for (Map.Entry<Integer, String> e : items.entrySet()) {
            if (e.getKey().intValue() < slots) {
                ItemStack stack = deserialize(e.getValue());
                if (stack != null) {
                    inv.setItem(e.getKey().intValue(), stack);
                } else {
                    // Never lose it: keep the raw data until it parses again.
                    holder.preserved.put(e.getKey(), e.getValue());
                    plugin.getLogger().warning("Backpack item slot "
                            + e.getKey() + " for " + player.getName()
                            + " failed to deserialize; raw data preserved.");
                }
            }
        }
        // Filler below storage (locked row when an unlock exists).
        ItemStack filler = icon(settings().fillerLocked,
                next == -1 ? "&8" : ShopText.apply(settings().lockedName,
                        "slots", String.valueOf(next)),
                next == -1 ? loreLines(java.util.Collections.<String>emptyList())
                        : loreLines(settings().lockedLore,
                        "slots", String.valueOf(next),
                        "player", player.getName()));
        for (int i = slots; i < 45; i++) inv.setItem(i, filler);
        fillNavRow(inv);
        nav(inv, backToShop ? "Shop" : "Menu");
        if (next != -1) {
            Long price = service.backpackPrice(next);
            inv.setItem(slots + 4, icon(Material.EMERALD,
                    ShopText.apply(settings().unlockName,
                            "slots", String.valueOf(next)),
                    loreLines(settings().unlockLore,
                            "slots", String.valueOf(next),
                            "price", price == null ? "?"
                                    : CoinMath.format(price.longValue()),
                            "amount", String.valueOf(next),
                            "player", player.getName())));
        }
        player.openInventory(inv);
        openBackpacks.put(player.getUniqueId(), holder);
        sound(player);
    }

    private void saveBackpack(Player player, Holder holder, boolean sync) {
        Map<Integer, String> existing =
                service.store().backpackItems(player.getUniqueId());
        Map<Integer, String> items = new HashMap<Integer, String>();
        // Slots beyond the open size (tier shrink) are never touched.
        for (Map.Entry<Integer, String> e : existing.entrySet()) {
            if (e.getKey().intValue() >= holder.slots) {
                items.put(e.getKey(), e.getValue());
            }
        }
        ItemStack[] contents = holder.inventory.getContents();
        for (int i = 0; i < holder.slots && i < contents.length; i++) {
            ItemStack s = contents[i];
            if (s != null && s.getType() != Material.AIR) {
                String data = serialize(s);
                if (data != null) {
                    items.put(Integer.valueOf(i), data);
                } else if (existing.containsKey(Integer.valueOf(i))) {
                    items.put(Integer.valueOf(i),
                            existing.get(Integer.valueOf(i)));
                    plugin.getLogger().warning("Backpack serialize failed slot "
                            + i + " for " + player.getName()
                            + "; previous data kept.");
                }
            } else if (holder.preserved.containsKey(Integer.valueOf(i))) {
                items.put(Integer.valueOf(i),
                        holder.preserved.get(Integer.valueOf(i)));
            }
        }
        existing.clear();
        existing.putAll(items);
        if (sync) service.store().saveBackpackSync(player.getUniqueId());
        else service.store().saveBackpack(player.getUniqueId());
    }

    /**
     * Admin backpack reset: drop the open view WITHOUT saving it, so
     * the close handler cannot resurrect items the reset deletes.
     */
    public void discardOpenBackpack(Player player) {
        openBackpacks.remove(player.getUniqueId());
        Inventory top = player.getOpenInventory().getTopInventory();
        if (top != null && top.getHolder() instanceof Holder) {
            player.closeInventory();
        }
    }

    /** Save the player's open backpack now (quit/death/disable/reload). */
    public void saveOpenBackpack(Player player) {
        Holder open = openBackpacks.get(player.getUniqueId());
        if (open != null) saveBackpack(player, open, true);
    }

    /** Reload/disable: save backpacks, stop animations, close our GUIs. */
    public void closeAll() {
        generation++;
        perkGui.closeAll();
        for (Player player : Bukkit.getOnlinePlayers()) {
            saveOpenBackpack(player);
            Holder sell = openSellBoxes.get(player.getUniqueId());
            if (sell != null) settleSellReturn(player, sell, false);
            Inventory top = player.getOpenInventory().getTopInventory();
            if (top != null && top.getHolder() instanceof Holder) {
                player.closeInventory();
            }
        }
        openBackpacks.clear();
        openSellBoxes.clear();
    }

    static String serialize(ItemStack stack) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            BukkitObjectOutputStream out = new BukkitObjectOutputStream(bytes);
            out.writeObject(stack);
            out.close();
            return Base64Coder.encodeLines(bytes.toByteArray());
        } catch (Exception e) {
            return null;
        }
    }

    static ItemStack deserialize(String data) {
        try {
            byte[] bytes = Base64Coder.decodeLines(data);
            BukkitObjectInputStream in =
                    new BukkitObjectInputStream(new ByteArrayInputStream(bytes));
            ItemStack stack = (ItemStack) in.readObject();
            in.close();
            return stack;
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- clicks ----------
    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder)) return;
        Holder holder = (Holder) event.getInventory().getHolder();
        if (!(event.getWhoClicked() instanceof Player)) {
            event.setCancelled(true);
            return;
        }
        Player player = (Player) event.getWhoClicked();
        // Re-check on click: revoking lotus.shop.use closes the GUI
        // path too (backpack close-save still preserves stored items).
        if (!player.hasPermission("lotus.shop.use")) {
            event.setCancelled(true);
            player.closeInventory();
            return;
        }
        int slot = event.getRawSlot();
        if (holder.generation != generation) {
            event.setCancelled(true);
            player.closeInventory();
            return;
        }

        if (holder.page.equals("backpack")) {
            handleBackpackClick(event, holder, player, slot);
            return;
        }
        if (holder.page.equals("sell")) {
            handleSellClick(event, holder, player, slot);
            return;
        }
        if (holder.page.equals("sell-confirm")) {
            handleSellConfirmClick(event, holder, player, slot);
            return;
        }

        // Shop/perks: cancel shift, number-key, hotbar-swap,
        // double-click collect, creative clone - everything. Only plain
        // left/right clicks inside the GUI act.
        event.setCancelled(true);
        if (slot < 0 || slot >= event.getInventory().getSize()) return;
        // Only plain left/right clicks act here (perks have their
        // own GUI/listener in PerkGui, shift toggles there).
        if (event.getClick() != ClickType.LEFT
                && event.getClick() != ClickType.RIGHT) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;
        sound(player);

        // Close barrier 53 is the same on every page here; Back 45
        // is per-page below (parent GUI, top-level: the menu).
        if (slot == LotusRouter.CLOSE_SLOT) {
            player.closeInventory();
            return;
        }
        if (holder.page.equals("shop-main")) {
            if (slot == LotusRouter.BACK_SLOT) {
                LotusRouter.openMenu(player); return;
            }
            if (slot == 38) { openSell(player, holder.fromMenu); return; }
            if (slot == 40) { openPerks(player); return; }
            if (slot == 42) { openBackpack(player, true, holder.fromMenu); return; }
            int[] slots = categorySlots(catalog().categories.size());
            for (int i = 0; i < slots.length; i++) {
                if (slot == slots[i]) {
                    openCategory(player, i, holder.fromMenu); return;
                }
            }
        } else if (holder.page.equals("shop-cat")) {
            if (slot == LotusRouter.BACK_SLOT) {
                openShop(player, holder.fromMenu); return;
            }
            if (holder.category < 0
                    || holder.category >= catalog().categories.size()) return;
            int index = itemIndexAt(holder.category, slot);
            if (index < 0) return;
            ShopCatalog.Item item =
                    catalog().categories.get(holder.category).items.get(index);
            if (event.getClick() == ClickType.RIGHT && item.multi) {
                openQuantity(player, holder.category, index, holder.fromMenu);
            } else {
                service.buy(player, item, 1);
                openCategory(player, holder.category, holder.fromMenu);
            }
        } else if (holder.page.equals("shop-qty")) {
            if (slot == LotusRouter.BACK_SLOT) {
                openCategory(player, holder.category, holder.fromMenu);
                return;
            }
            int qty = quantityAtSlot(slot);
            if (qty < 0) return;
            if (holder.category < 0
                    || holder.category >= catalog().categories.size()) return;
            ShopCatalog.Category cat = catalog().categories.get(holder.category);
            if (holder.item < 0 || holder.item >= cat.items.size()) return;
            service.buy(player, cat.items.get(holder.item), qty);
            openQuantity(player, holder.category, holder.item,
                    holder.fromMenu);
        }
    }

    private void handleBackpackClick(InventoryClickEvent event, Holder holder,
                                     Player player, int slot) {
        // Collect/clone can pull locked-row icons into the cursor: never.
        if (event.getClick() == ClickType.DOUBLE_CLICK
                || event.getClick() == ClickType.CREATIVE
                || event.getAction() == InventoryAction.COLLECT_TO_CURSOR
                || event.getAction() == InventoryAction.CLONE_STACK) {
            event.setCancelled(true);
            return;
        }
        boolean inTop = slot >= 0 && slot < holder.inventory.getSize();
        if (inTop && slot >= holder.slots) {
            // Locked row + nav row only: cancel every move type
            // (shift/number/hotbar/drop) so nothing can be pushed
            // into a locked/filler/button slot; plain left/right
            // clicks run Back / Close / Unlock.
            event.setCancelled(true);
            if (event.getClick() != ClickType.LEFT
                    && event.getClick() != ClickType.RIGHT) return;
            if (slot == LotusRouter.BACK_SLOT) {
                saveBackpack(player, holder, true);
                openBackpacks.remove(player.getUniqueId());
                if (holder.backToShop) openShop(player, holder.fromMenu);
                else LotusRouter.openMenu(player);
                return;
            }
            if (slot == LotusRouter.CLOSE_SLOT) {
                player.closeInventory(); // onClose saves
                return;
            }
            int next = service.nextBackpackSlots(player);
            if (next != -1 && slot == holder.slots + 4) {
                saveBackpack(player, holder, true);
                int grown = service.unlockBackpack(player);
                if (grown != -1) {
                    openBackpacks.remove(player.getUniqueId());
                    openBackpackFresh(player, holder.backToShop,
                            holder.fromMenu);
                }
            }
            return;
        }
        if (event.getClick() == ClickType.SHIFT_LEFT
                || event.getClick() == ClickType.SHIFT_RIGHT) {
            // Manual transfer only, same rule as the sell box:
            // vanilla shift-move from the player inventory could
            // land the stack on a locked/nav slot.
            event.setCancelled(true);
            shiftBackpackTransfer(event, holder, player, slot, inTop);
            scheduleBackpackSave(player, holder);
            return;
        }
        // Storage slots + player inventory: vanilla moves (pick up,
        // place, swap, number-key, offhand swap, drop key, click
        // outside to drop) are atomic. Cancelling the player-
        // inventory half made the backpack unusable: the player
        // could never pick an item up to place it. Persist next
        // tick so a crash after moving backpack -> inventory with
        // playerdata autosaved cannot duplicate the stack.
        scheduleBackpackSave(player, holder);
    }

    /** Shift-click transfer storage <-> player inventory, leftover stays. */
    private void shiftBackpackTransfer(InventoryClickEvent event,
                                       Holder holder, Player player,
                                       int slot, boolean inTop) {
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;
        if (inTop) {
            // Storage -> player inventory, leftover stays in storage.
            ItemStack moving = clicked.clone();
            holder.inventory.setItem(slot, null);
            Map<Integer, ItemStack> leftover =
                    player.getInventory().addItem(moving);
            for (ItemStack rest : leftover.values()) {
                holder.inventory.setItem(slot, rest);
            }
        } else {
            // Player inventory -> storage: merge similar, then empty.
            int left = clicked.getAmount();
            int max = Math.max(1, clicked.getType().getMaxStackSize());
            for (int i = 0; i < holder.slots; i++) {
                if (left <= 0) break;
                ItemStack existing = holder.inventory.getItem(i);
                if (existing != null && existing.isSimilar(clicked)
                        && existing.getAmount() < max) {
                    int move = Math.min(left, max - existing.getAmount());
                    existing.setAmount(existing.getAmount() + move);
                    left -= move;
                }
            }
            for (int i = 0; i < holder.slots; i++) {
                if (left <= 0) break;
                ItemStack existing = holder.inventory.getItem(i);
                if (existing == null || existing.getType() == Material.AIR) {
                    ItemStack placed = clicked.clone();
                    placed.setAmount(Math.min(left, max));
                    holder.inventory.setItem(i, placed);
                    left -= placed.getAmount();
                }
            }
            if (left <= 0) {
                event.getClickedInventory().setItem(event.getSlot(), null);
            } else if (left < clicked.getAmount()) {
                ItemStack remaining = clicked.clone();
                remaining.setAmount(left);
                event.getClickedInventory().setItem(event.getSlot(), remaining);
            }
        }
    }

    private int itemIndexAt(int catIndex, int slot) {
        int s = 10, index = 0;
        int count = catalog().categories.get(catIndex).items.size();
        while (index < count) {
            if (s % 9 == 8) s += 2;
            if (s >= 45) break;
            if (s == slot) return index;
            s++; index++;
        }
        return -1;
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder)) return;
        Holder holder = (Holder) event.getInventory().getHolder();
        if (holder.page.equals("sell-confirm")) {
            event.setCancelled(true);
            return;
        }
        if (holder.page.equals("sell")) {
            for (int slot : event.getRawSlots()) {
                if (slot >= 0 && slot < holder.inventory.getSize()
                        && !isSellBoxSlot(slot)) {
                    event.setCancelled(true);
                    return;
                }
            }
            if (event.getWhoClicked() instanceof Player) {
                scheduleSellRefresh((Player) event.getWhoClicked(), holder);
            }
            return;
        }
        if (!holder.page.equals("backpack")) {
            event.setCancelled(true);
            return;
        }
        for (int slot : event.getRawSlots()) {
            if (slot >= holder.slots && slot < event.getInventory().getSize()) {
                event.setCancelled(true);
                return;
            }
        }
        if (event.getWhoClicked() instanceof Player) {
            scheduleBackpackSave((Player) event.getWhoClicked(), holder);
        }
    }

    /**
     * Persist the open backpack one tick after a storage move, so
     * the DB never lags the player's autosaved inventory by more
     * than a tick. Guarded by holder identity: unlock/reopen and
     * close-save already persisted their own snapshot.
     */
    private void scheduleBackpackSave(final Player player,
                                      final Holder holder) {
        Bukkit.getScheduler().runTask(plugin, new Runnable() {
            public void run() {
                if (openBackpacks.get(player.getUniqueId()) != holder) {
                    return;
                }
                saveBackpack(player, holder, true);
            }
        });
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder)) return;
        Holder holder = (Holder) event.getInventory().getHolder();
        if (!(event.getPlayer() instanceof Player)) return;
        Player player = (Player) event.getPlayer();
        if (holder.page.equals("sell")) {
            if (!holder.sellTransition) {
                settleSellReturn(player, holder, true);
            }
            return;
        }
        if (holder.page.equals("sell-confirm")) {
            Holder box = holder.sellBox;
            if (box != null && !box.sellTransition) {
                settleSellReturn(player, box, true);
            }
            return;
        }
        if (holder.page.equals("backpack")) {
            saveBackpack(player, holder, true);
            if (openBackpacks.get(player.getUniqueId()) == holder) {
                openBackpacks.remove(player.getUniqueId());
            }
        }
    }

    static String rarityColor(String rarity) {
        // One rarity palette with perks (incl. UNCOMMON green).
        return PerkMath.rarityColor(rarity);
    }
    /** Lore-standard footer: bold rarity + category, rarity colour. */
    static String rarityLine(String rarity, ShopCatalog.Category cat) {
        String label = cat == null ? ""
                : ShopText.strip(ShopText.color(cat.name))
                        .toUpperCase(java.util.Locale.ROOT);
        return rarityColor(rarity) + "&l\u2726 " + rarity
                + (label.isEmpty() ? "" : " \u00b7 " + label)
                + " \u2726";
    }
    static String trim(double v) {
        return v == Math.floor(v) ? String.valueOf((long) v)
                : String.valueOf(Math.round(v * 10) / 10.0);
    }
}
