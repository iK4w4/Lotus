package io.github.ik4w4.lotus.enchants;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * /lotus enchants GUI for the item in hand. 54 slots, every slot
 * filled: black border, uniform dark-gray inner fill, purple corners
 * only. Slot 4 is a clone preview of the hand item (count 1) with its
 * current Lotus enchants, purse, XP levels and enchants count/max.
 * Row 1 holds the Weapon / Tool / Armor / Ultimate category tabs
 * (active tab glints; the tab matching the hand item opens first).
 * Rows 2-4 show only enchants that apply to this item in the active
 * tab, centred; a tab with none shows one labelled empty card.
 * Bottom row: Back-to-Menu arrow 45, Legend book 49, Close
 * barrier 53 (docs/GUI-STANDARD.md). The
 * holder carries the opened-from-menu flag; direct opens still
 * go Back to the menu.
 *
 * Left-click buys the next tier (Coins + XP levels), right-click or
 * shift-click removes for the partial refund (no remove-mode
 * toggle). All clicks/drags are cancelled and
 * the hand item is re-validated on every click, so swapping items
 * mid-menu can never enchant the wrong stack. Refreshes happen in
 * place (same inventory) so prices/tiers/purse are never stale and
 * the cursor never resets. Every count is 1. Titles/materials/sounds
 * from config gui.*, every string from messages.yml.
 */
public final class EnchantsGui implements Listener {

    /** Category tabs, row 1. WEAPON_TOOL enchants appear in both
     *  the Weapon and Tool tabs. */
    enum Tab {
        WEAPON(10, "NETHERITE_SWORD", "Weapon"),
        TOOL(12, "DIAMOND_PICKAXE", "Tool"),
        ARMOR(14, "DIAMOND_CHESTPLATE", "Armor"),
        ULTIMATE(16, "END_CRYSTAL", "Ultimate");
        final int slot;
        final String iconMaterial;
        final String display;
        Tab(int slot, String iconMaterial, String display) {
            this.slot = slot;
            this.iconMaterial = iconMaterial;
            this.display = display;
        }
        String key() { return name().toLowerCase(Locale.ROOT); }
        static Tab bySlot(int slot) {
            for (Tab t : values()) if (t.slot == slot) return t;
            return null;
        }
    }

    static final class Holder implements InventoryHolder {
        Inventory inv;
        ItemStack expected;
        Tab tab = Tab.WEAPON;
        boolean fromMenu;
        final Map<Integer, EnchantDef> bySlot =
                new HashMap<Integer, EnchantDef>();
        public Inventory getInventory() { return inv; }
    }

    static final int HEADER_SLOT = 4;
    static final int EMPTY_SLOT = 31;
    static final int BACK_SLOT = LotusRouter.BACK_SLOT;
    static final int HELP_SLOT = 49;
    static final int CLOSE_SLOT = LotusRouter.CLOSE_SLOT;

    private final LotusEnchantsPlugin plugin;
    private final EnchantsService service;
    private final Map<UUID, Long> clickGuard = new HashMap<UUID, Long>();

    EnchantsGui(LotusEnchantsPlugin plugin, EnchantsService service) {
        this.plugin = plugin;
        this.service = service;
    }

    // ---- Pure layout / category helpers (unit-tested) ----

    /** Tab matching the hand item; axes count as weapons. */
    static Tab defaultTab(String material) {
        if (EnchantMath.isArmor(material)) return Tab.ARMOR;
        if (EnchantMath.isWeapon(material)) return Tab.WEAPON;
        if (EnchantMath.isTool(material) || EnchantMath.isHoe(material)) {
            return Tab.TOOL;
        }
        return Tab.WEAPON; // no enchant applies: GUI will not open
    }

    /**
     * Category membership, before the applies-to-item check.
     * Ultimate enchants live ONLY in the Ultimate tab, never
     * duplicated in Weapon/Tool/Armor. The one deliberate overlap
     * is Experience (WEAPON_TOOL): it applies to both, so it
     * shows in both category views for the held item.
     */
    static boolean inTab(Tab tab, EnchantDef def) {
        if (tab == null || def == null) return false;
        if (tab == Tab.ULTIMATE) return def.isUltimate();
        if (def.isUltimate()) return false;
        switch (tab) {
            case WEAPON:
                return def.applies == EnchantDef.Applies.WEAPON
                        || def.applies == EnchantDef.Applies.WEAPON_TOOL;
            case TOOL:
                return def.applies == EnchantDef.Applies.TOOL
                        || def.applies == EnchantDef.Applies.HOE
                        || def.applies == EnchantDef.Applies.WEAPON_TOOL;
            case ARMOR:
                return def.applies == EnchantDef.Applies.ARMOR
                        || def.applies == EnchantDef.Applies.BOOTS;
            default:
                return false; // ULTIMATE handled above
        }
    }

    static boolean shownInTab(Tab tab, EnchantDef def, String material) {
        return inTab(tab, def) && EnchantMath.appliesTo(def, material);
    }

    static int countInTab(Tab tab, String material) {
        int n = 0;
        for (EnchantDef def : EnchantDef.values()) {
            if (shownInTab(tab, def, material)) n++;
        }
        return n;
    }

    /**
     * Centred grid slots (rows 2-4, cols 1-7) for {@code count}
     * cards: one centred middle row up to 7, otherwise balanced
     * across all three rows so no row looks sparse.
     */
    static int[] cardSlots(int count) {
        count = Math.min(count, 21); // 3 inner rows max
        if (count <= 0) return new int[0];
        int rows = count <= 7 ? 1 : 3;
        int startRow = rows == 1 ? 3 : 2;
        int[] slots = new int[count];
        int at = 0;
        for (int r = 0; r < rows; r++) {
            int inRow = count / rows + (r < count % rows ? 1 : 0);
            int startCol = 1 + (7 - inRow) / 2;
            for (int i = 0; i < inRow; i++) {
                slots[at++] = (startRow + r) * 9 + startCol + i;
            }
        }
        return slots;
    }

    /** Tier pips, e.g. current 2 of 5 -> two filled, three empty. */
    static String pips(int current, int max) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < max; i++) {
            out.append(i < current ? '●' : '○');
        }
        return out.toString();
    }

    /**
     * Exact effect value at a tier: strength*tier, except Sugar
     * Rush (Speed level), Feather Falling+ (its hard cap) and the
     * single-tier enchants.
     */
    static double effectValue(EnchantDef def, int tier, double strength) {
        return EnchantMath.effectValue(def, tier, strength);
    }

    /** Secondary exact number for effect templates ({extra}). */
    private static double effectExtra(EnchantDef def, EnchantsConfig c) {
        switch (def) {
            case LIFESTEAL: return c.lifestealCap;
            case CRITICAL: return c.criticalBonusPercent;
            case GIANT_KILLER: return c.giantKillerCapPercent;
            case THUNDERLORD: return c.thunderlordHits;
            case COMBO: return c.comboMaxStacks;
            case SOUL_EATER: return c.soulEaterCap;
            case PROTECTION_PLUS: return c.protectionCapPercent;
            case FEATHER_FALLING_PLUS: return c.fallReductionCapPercent;
            case WISDOM: return c.wisdomCapPercent;
            case THORNS_PLUS: return c.thornsCapPercent;
            case CHIMERA: return c.chimeraCapPercent;
            case FATAL_TEMPO: return c.fatalTempoMaxStacks;
            case INFERNO: return c.infernoHits;
            case SWARM: return c.swarmCapPercent;
            case LEGION: return c.legionCapPercent;
            case LAST_STAND: return c.lastStandCapPercent;
            default: return 0;
        }
    }

    // ---- Build ----

    /** Open for the hand item; false (with message) when not gear. */
    boolean open(Player p) {
        boolean fromMenu = LotusRouter.consumeMenuOrigin(p);
        EnchantsConfig c = service.config();
        EnchantsMessages m = service.messages();
        if (!c.featGui) {
            p.sendMessage(m.get("feature-disabled"));
            return false;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand == null || hand.getType() == Material.AIR
                || !EnchantMath.hasApplicableEnchant(hand.getType().name())) {
            p.sendMessage(m.get("hold-item"));
            return false;
        }
        Holder holder = new Holder();
        holder.expected = hand.clone();
        holder.tab = defaultTab(hand.getType().name());
        holder.fromMenu = fromMenu;
        Inventory inv = Bukkit.createInventory(holder, 54,
                m.format(c.titleGui));
        holder.inv = inv;
        fill(p, holder, hand);
        p.openInventory(inv);
        c.soundOpen.play(p);
        return true;
    }

    /** (Re)fill all 54 slots in place; never leaves a slot empty. */
    private void fill(Player p, Holder holder, ItemStack hand) {
        EnchantsConfig c = service.config();
        EnchantsMessages m = service.messages();
        Inventory inv = holder.inv;
        holder.bySlot.clear();
        String blank = m.get("gui-filler-name");
        ItemStack filler = item(c.guiFiller, blank, null, false);
        ItemStack inner = item(c.guiChecker, blank, null, false);
        ItemStack corner = item(c.guiCorner, blank, null, false);
        ItemStack accent = item(c.guiAccent, blank, null, false);
        for (int i = 0; i < 54; i++) {
            int row = i / 9, col = i % 9;
            boolean border = row == 0 || row == 5 || col == 0 || col == 8;
            inv.setItem(i, border ? filler : inner);
        }
        inv.setItem(0, corner); inv.setItem(8, corner);
        // Accent separators between the tabs (same gray by default).
        inv.setItem(11, accent); inv.setItem(13, accent);
        inv.setItem(15, accent);

        Map<EnchantDef, Integer> have = service.items().read(hand);
        long balance = LotusCoreApi.get().economy()
                .getBalance(p.getUniqueId());
        inv.setItem(HEADER_SLOT, preview(p, hand, have, balance));
        for (Tab tab : Tab.values()) {
            inv.setItem(tab.slot, tabItem(holder, tab, hand));
        }

        List<EnchantDef> shown = new ArrayList<EnchantDef>();
        for (EnchantDef def : EnchantDef.values()) {
            if (shownInTab(holder.tab, def, hand.getType().name())) {
                shown.add(def);
            }
        }
        if (shown.isEmpty()) {
            inv.setItem(EMPTY_SLOT, item(c.guiHeader,
                    m.get("gui-empty-name"),
                    m.getList("gui-empty-lore",
                            "category", holder.tab.display,
                            "item", pretty(hand.getType().name())),
                    false));
        } else {
            int[] slots = cardSlots(shown.size());
            for (int i = 0; i < slots.length; i++) {
                holder.bySlot.put(slots[i], shown.get(i));
                inv.setItem(slots[i],
                        card(p, holder, shown.get(i), have, balance));
            }
        }

        inv.setItem(BACK_SLOT, item(Material.ARROW,
                m.get("gui-back-name"),
                m.getList("gui-back-lore"), false));
        // Close is always the slot-53 barrier; gui.close is legacy.
        inv.setItem(CLOSE_SLOT, item(Material.BARRIER,
                m.get("gui-close-name"),
                m.getList("gui-close-lore-full"), false));
        // Legend 49 is the one help book (right/shift-click removes).
        inv.setItem(HELP_SLOT, item(Material.BOOK,
                m.get("gui-help-name"),
                m.getList("gui-help-lore",
                        "max", c.maxPerItem,
                        "percent", trimNumber(c.refundPercent)),
                false));
    }

    /** Clone of the hand item, count 1, with preview lore. */
    private ItemStack preview(Player p, ItemStack hand,
                              Map<EnchantDef, Integer> have, long balance) {
        EnchantsConfig c = service.config();
        EnchantsMessages m = service.messages();
        ItemStack clone = hand.clone();
        clone.setAmount(1);
        String itemName = pretty(hand.getType().name());
        ItemMeta meta = clone.getItemMeta();
        if (meta != null && meta.hasDisplayName()
                && meta.getDisplayName() != null
                && !EnchantsText.strip(meta.getDisplayName())
                        .trim().isEmpty()) {
            itemName = EnchantsText.strip(meta.getDisplayName()).trim();
        }
        // Compact (max 8 even when an admin raises
        // max-enchants-per-item past the default 8): label,
        // enchants two per line (first 3 pair lines + "+N more"
        // when they overflow), purse, click hint.
        List<String> lore = new ArrayList<String>();
        lore.add(m.get("gui-preview-enchants-label",
                "count", EnchantMath.normalCount(have),
                "ultimate", EnchantMath.ultimateCount(have),
                "max", c.maxPerItem));
        if (have.isEmpty()) {
            lore.add(m.get("gui-preview-none"));
        } else {
            List<String> singles = new ArrayList<String>();
            for (Map.Entry<EnchantDef, Integer> e
                    : EnchantMath.ordered(have).entrySet()) {
                singles.add(m.get("gui-preview-enchant",
                        "color", e.getKey().isUltimate() ? "&d&l" : "&9",
                        "enchant", e.getKey().display,
                        "roman", EnchantMath.roman(
                                e.getValue().intValue())));
            }
            // Two per line only when the joined line fits 32.
            List<String> pairs = EnchantLore.pairLines(
                    singles, " &7\u00b7 ");
            if (pairs.size() <= 4) {
                lore.addAll(pairs);
            } else {
                lore.addAll(pairs.subList(0, 3));
                int shownSingles = 0;
                for (String line : pairs.subList(0, 3)) {
                    shownSingles += line.contains("\u00b7") ? 2 : 1;
                }
                lore.add(m.get("gui-preview-more", "count",
                        have.size() - shownSingles));
            }
        }
        lore.add(m.get("gui-preview-purse",
                "coins", CoinMath.format(balance),
                "levels", p.getLevel()));
        // No click hint: the header preview is not clickable
        // (buy/remove hints live on the enchant cards).
        if (meta != null) {
            meta.setDisplayName(EnchantsText.color(m.get("gui-header-name", "item", itemName)));
            meta.setLore(cleanLore(lore));
            meta.addItemFlags(ItemFlag.values());
            clone.setItemMeta(meta);
        }
        return clone;
    }

    private ItemStack tabItem(Holder holder, Tab tab, ItemStack hand) {
        EnchantsMessages m = service.messages();
        boolean active = holder.tab == tab;
        List<String> lore = new ArrayList<String>();
        lore.add(m.get("gui-tab-" + tab.key() + "-desc"));
        lore.add(m.get("gui-tab-count",
                "count", countInTab(tab, hand.getType().name()),
                "item", pretty(hand.getType().name()))
                + (active ? " &7\u00b7 " + m.get("gui-tab-active") : ""));
        if (!active) {
            lore.add(m.get("gui-tab-click", "category", tab.display));
        }
        Material icon = Material.matchMaterial(tab.iconMaterial);
        if (icon == null || !icon.isItem()) icon = Material.BOOK;
        return item(icon,
                m.get("gui-tab-" + tab.key() + "-name",
                        "color", active ? "&d" : "&7"),
                lore, active);
    }

    private ItemStack card(Player p, Holder holder, EnchantDef def,
                           Map<EnchantDef, Integer> have, long balance) {
        EnchantsConfig c = service.config();
        EnchantsMessages m = service.messages();
        int current = have.containsKey(def) ? have.get(def).intValue() : 0;
        boolean enabled = c.isEnabled(def);
        boolean maxed = current >= def.maxTier;
        EnchantDef conflict = EnchantMath.conflictIn(have, def);
        boolean itemFull = current == 0
                && EnchantMath.slotFull(have, def, c.maxPerItem);
        boolean buyable = enabled && !maxed && conflict == null && !itemFull;
        long coins = maxed ? 0 : service.coinCost(def, current + 1);
        int xp = maxed ? 0 : service.xpLevelCost(def, current + 1);
        boolean affordCoins = balance >= coins;
        boolean affordXp = p.getLevel() >= xp;

        // SkyBlock card (EnchantLore): pips, exact effect
        // (no duplicate description line), cost, status only
        // when blocked, click hint, blank, short footer.
        // cleanLore wraps every line to 32 visible chars.
        List<String> lore = new ArrayList<String>();
        lore.add(m.get("gui-pips",
                "pips", pips(current, def.maxTier),
                "current", current, "max", def.maxTier));
        if (current > 0 && !maxed) {
            lore.add(m.get("gui-effect-current",
                    "effect", effectText(def, current)));
            lore.add(m.get("gui-effect-both",
                    "current", effectText(def, current),
                    "next", effectText(def, current + 1)));
        } else if (maxed) {
            lore.add(m.get("gui-effect-current",
                    "effect", effectText(def, current)));
        } else {
            lore.add(m.get("gui-effect-next",
                    "effect", effectText(def, current + 1)));
        }
        if (!maxed) {
            String cost = m.get("gui-cost-next",
                    "coins", CoinMath.format(coins), "xp", xp);
            if (buyable && !affordCoins) {
                cost += m.get("gui-need-coins",
                        "coins", CoinMath.format(coins - balance));
            }
            if (buyable && !affordXp) {
                cost += m.get("gui-need-xp",
                        "xp", xp - p.getLevel());
            }
            lore.add(cost);
        }
        // One status line, only when something blocks or warns.
        // Owned/available/MAX need no line: name + pips show it.
        if (!enabled) {
            lore.add(m.get("gui-state-disabled"));
        } else if (conflict != null) {
            lore.add(m.get("gui-state-conflict",
                    "other", conflict.display));
        } else if (itemFull) {
            lore.add(m.get("gui-status-full",
                    "count", EnchantMath.normalCount(have), "max", c.maxPerItem));
        }
        if (buyable && current > 0) {
            lore.add(m.get("gui-click-both"));
        } else if (buyable) {
            lore.add(m.get("gui-click-buy"));
        } else if (current > 0) {
            lore.add(m.get("gui-click-remove"));
        }
        if (current > 0) {
            // Refund clarity: percent of TOTAL paid for all
            // tiers (never more than paid), Coins and XP points
            // on clean separate lines.
            lore.add(m.get("gui-refund-suffix",
                    "percent", EnchantMath.trimNumber(
                            c.refundPercent),
                    "paid", CoinMath.format(
                            service.totalPaid(def, current)),
                    "coins", CoinMath.format(
                            service.coinRefund(def, current)),
                    "xp", CoinMath.format(
                            service.xpPointRefund(def, current))));
            lore.add(m.get("gui-refund-coins",
                    "coins", CoinMath.format(
                            service.coinRefund(def, current))));
            lore.add(m.get("gui-refund-xp",
                    "xp", CoinMath.format(
                            service.xpPointRefund(def, current))));
        } else {
            lore.add("");
        }
        // Rarity-coloured footer even when an older messages.yml
        // template still starts with a grey code and no {color}.
        String footer = m.get("gui-rarity-footer",
                "color", def.rarity.color,
                "rarity", def.rarity.display,
                "applies", def.applies.display,
                "category", holder.tab.display);
        footer = EnchantsText.color(def.rarity.color + "&l")
                + footer.replaceFirst("^(\u00a7[0-9a-fk-orx])+", "");
        lore.add(footer);

        Material icon = Material.matchMaterial(def.iconMaterial);
        if (icon == null || !icon.isItem()) icon = Material.BOOK;
        if (!enabled) icon = c.guiDisabled; // locked: disabled gray
        // Conflict keeps its icon; maxed keeps its icon + gold glint.
        String nameColor = !enabled ? "&7"
                : maxed ? "&6"
                : def.isUltimate() ? "&d&l" : "&9";
        return item(icon,
                m.get("gui-enchant-name", "color", nameColor,
                        "enchant", def.display,
                        "roman", current > 0
                                ? EnchantMath.roman(current) : ""),
                lore, maxed);
    }

    /** Exact effect text at a tier, from live config strength. */
    private String effectText(EnchantDef def, int tier) {
        EnchantsConfig c = service.config();
        double value = effectValue(def, tier, c.strength(def));
        if (def == EnchantDef.SCAVENGER) {
            // Live difficulty-scaled Coins actually paid per kill.
            value = EnchantsDifficulty.scaleReward(Math.round(value));
        }
        double extra = def == EnchantDef.VENOM
                ? EnchantLore.venomLevel(tier)
                : effectExtra(def, c);
        return service.messages().get("gui-effect-" + def.id,
                "value", def == EnchantDef.SUGAR_RUSH
                        ? EnchantMath.roman((int) value)
                        : trimNumber(value),
                "extra", def == EnchantDef.VENOM
                        ? EnchantMath.roman((int) extra)
                        : trimNumber(extra),
                "tier", tier,
                "roman", EnchantMath.roman(tier));
    }

    /** At most one blank line total; never leading/trailing. */
    /** GUI-card lore: one blank max, 8-line hard cap (Core). */
    static List<String> cleanLore(List<String> lore) {
        // Colour at the boundary: raw '&' lines must never reach
        // the client (pre-coloured section text is untouched).
        java.util.List<String> coloured =
                new java.util.ArrayList<String>();
        if (lore != null) {
            for (String line : lore) {
                coloured.add(EnchantsText.color(line));
            }
        }
        return io.github.ik4w4.lotus.core.util.Text
                .compactLore(EnchantLore.wrapAll(coloured));
    }

    static String trimNumber(double v) {
        return EnchantMath.trimNumber(v);
    }

    static String pretty(String material) {
        String[] parts = material.toLowerCase(Locale.ROOT).split("_");
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (out.length() > 0) out.append(' ');
            if (!part.isEmpty()) {
                out.append(Character.toUpperCase(part.charAt(0)))
                   .append(part.substring(1));
            }
        }
        return out.toString();
    }

    /** Every GUI item has count 1; counts are never used as data. */
    static ItemStack item(Material material, String name, List<String> lore,
                          boolean glint) {
        ItemStack stack = new ItemStack(material == null
                || !material.isItem() ? Material.BOOK : material, 1);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(EnchantsText.color(name));
            if (lore != null) meta.setLore(cleanLore(lore));
            meta.addItemFlags(ItemFlag.values());
            if (glint) {
                org.bukkit.enchantments.Enchantment e =
                        org.bukkit.enchantments.Enchantment.getByKey(
                                NamespacedKey.minecraft("unbreaking"));
                if (e == null) {
                    e = org.bukkit.enchantments.Enchantment.getByKey(
                            NamespacedKey.minecraft("durability"));
                }
                if (e != null) meta.addEnchant(e, 1, true);
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    private void playClick(Player p, float pitch) {
        try {
            p.playSound(p.getLocation(),
                    Sound.valueOf("UI_BUTTON_CLICK"), 0.5f, pitch);
        } catch (IllegalArgumentException ignored) {
            // Sound name differs on this version; clicks stay silent.
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player p = (Player) event.getWhoClicked();
        if (!p.hasPermission("lotus.enchants.use")) {
            p.closeInventory();
            return;
        }
        if (event.getClickedInventory() != event.getInventory()) return;
        Holder holder = (Holder) event.getInventory().getHolder();
        int slot = event.getRawSlot();
        if (slot == CLOSE_SLOT) {
            p.closeInventory();
            return;
        }
        if (slot == BACK_SLOT) {
            LotusRouter.openMenu(p);
            return;
        }
        Tab tab = Tab.bySlot(slot);
        EnchantDef def = holder.bySlot.get(slot);
        if (tab == null && def == null) return;
        long now = System.currentTimeMillis();
        Long last = clickGuard.get(p.getUniqueId());
        if (last != null && now - last.longValue() < 150) return;
        clickGuard.put(p.getUniqueId(), now);

        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand == null || hand.getType() == Material.AIR
                || !EnchantMath.hasApplicableEnchant(hand.getType().name())) {
            p.closeInventory();
            return;
        }
        if (tab != null) {
            if (holder.tab != tab) {
                holder.tab = tab;
                // The preview now shows the current hand item, so
                // it becomes the expected stack for the next buy.
                holder.expected = hand.clone();
                playClick(p, 1.2f);
                fill(p, holder, hand);
            }
            return;
        }
        // Only the documented clicks act: left buys, right/shift
        // removes. Number-key, drop, double and middle clicks
        // must never buy or strip an enchant.
        ClickType click = event.getClick();
        if (click != ClickType.LEFT && click != ClickType.RIGHT
                && click != ClickType.SHIFT_LEFT
                && click != ClickType.SHIFT_RIGHT) return;
        boolean remove = click == ClickType.RIGHT
                || click == ClickType.SHIFT_LEFT
                || click == ClickType.SHIFT_RIGHT;
        boolean changed = remove
                ? service.remove(p, def, holder.expected)
                : service.buy(p, def, holder.expected);
        if (!changed) {
            service.config().soundDenied.play(p);
        }
        // Refresh in place so prices/tiers/purse are never stale.
        hand = p.getInventory().getItemInMainHand();
        if (hand != null && hand.getType() != Material.AIR
                && EnchantMath.hasApplicableEnchant(hand.getType().name())) {
            holder.expected = hand.clone();
            fill(p, holder, hand);
        } else {
            p.closeInventory();
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    void closeAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory() != null
                    && p.getOpenInventory().getTopInventory().getHolder()
                            instanceof Holder) {
                p.closeInventory();
            }
        }
        clickGuard.clear();
    }
}
