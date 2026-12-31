package io.github.ik4w4.lotus.core.gui;

import io.github.ik4w4.lotus.core.LotusCorePlugin;
import io.github.ik4w4.lotus.core.api.GuiNavigation;
import io.github.ik4w4.lotus.core.api.ServerProfile;
import io.github.ik4w4.lotus.core.preset.PresetService;
import io.github.ik4w4.lotus.core.util.ItemBuilder;
import io.github.ik4w4.lotus.core.util.Messages;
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
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Canonical setup flow, identical on Paper and Fabric/NeoForge
 * (mod CoreModule.openSetup/openFeatures/openAdminHub):
 * /lotus setup = profile cards spaced 20/22/24/30/32, Difficulty
 * cycle 38, Feature Toggles 40, Admin Hub 42, Legend 49;
 * /lotus features = paginated toggle grid (28/page, Prev 47 /
 * Page 49 / Next 51, Back 45 to Setup); /lotus admin = hub grid
 * dispatching the same admin commands (Back 45 to Menu).
 * Header 4, Back 45 ARROW, Close 53 BARRIER, black border, gray
 * inner, purple corners 0/8. One control per job per page.
 * Applying a profile writes configs and reloads live via
 * PresetService; a feature flip does the same via setFeature
 * and marks the profile custom; difficulty cycles through the
 * /lotus difficulty command path (same write + reload + custom
 * mark), so GUI and command can never drift.
 */
public final class SetupGui implements Listener {

    private enum Page { SETUP, FEATURES, ADMIN }

    private static final class Holder implements InventoryHolder {
        private Inventory inventory;
        private Page page = Page.SETUP;
        private int featurePage;
        /** Snapshot rows {module, feature} for the open page. */
        private final List<String[]> featureRows =
                new ArrayList<String[]>();
        @Override public Inventory getInventory() { return inventory; }
    }

    public static final int SIZE = 54;
    public static final int HEADER_SLOT = 4;
    public static final int BACK_SLOT = 45;
    public static final int CLOSE_SLOT = 53;
    static final int[] SLOTS = {20, 22, 24, 30, 32};
    static final int DIFFICULTY_SLOT = 38;
    static final int FEATURES_SLOT = 40;
    static final int ADMIN_SLOT = 42;
    private static final String[] MATERIALS = {
            "GREEN_BED", "NETHER_STAR", "WITHER_SKELETON_SKULL",
            "FEATHER", "CRAFTING_TABLE"};
    private static final String[] COLORS = {"&a", "&d", "&c", "&f", "&e"};
    private static final String[] DIFFICULTIES = {
            "super-easy", "easy", "normal", "hard", "custom"};
    /** Feature page size: mod openFeatures per=28. */
    static final int FEATURES_PER_PAGE = 28;
    private static final String[][] CONFIG_MODULES = {
            {"core", "LotusCore"}, {"skills", "LotusSkills"},
            {"shop", "LotusShop"}, {"world", "LotusWorld"},
            {"enchants", "LotusEnchants"}, {"chance", "LotusChance"},
            {"pets", "LotusPets"}};
    private final LotusCorePlugin plugin;
    private final PresetService presets;
    private final Messages messages;

    public SetupGui(LotusCorePlugin plugin, PresetService presets,
                    Messages messages) {
        this.plugin = plugin;
        this.presets = presets;
        this.messages = messages;
    }

    /** Mod Gui.grid: symmetric, never left-aligned. */
    static int[] grid(int n) {
        if (n <= 7) {
            switch (Math.max(0, n)) {
                case 0: return new int[0];
                case 1: return new int[]{22};
                case 2: return new int[]{21, 23};
                case 3: return new int[]{20, 22, 24};
                case 4: return new int[]{19, 21, 23, 25};
                case 5: return new int[]{20, 22, 24, 30, 32};
                case 6: return new int[]{20, 22, 24, 29, 31, 33};
                default: return new int[]{10, 12, 14, 16, 20, 22, 24};
            }
        }
        if (n <= 14) {
            int[] row2;
            switch (n - 7) {
                case 1: row2 = new int[]{22}; break;
                case 2: row2 = new int[]{21, 23}; break;
                case 3: row2 = new int[]{20, 22, 24}; break;
                case 4: row2 = new int[]{19, 21, 23, 25}; break;
                case 5: row2 = new int[]{20, 21, 22, 23, 24}; break;
                case 6: row2 = new int[]{19, 20, 21, 22, 23, 24}; break;
                default: row2 = new int[]{19, 20, 21, 22, 23, 24, 25};
            }
            int[] out = new int[n];
            for (int i = 0; i < 7; i++) out[i] = 10 + i;
            System.arraycopy(row2, 0, out, 7, n - 7);
            return out;
        }
        int rows = n <= 21 ? 3 : 4;
        int[] out = new int[n];
        int i = 0;
        for (int r = 1; r <= rows && i < n; r++) {
            for (int c = 1; c <= 7 && i < n; c++) out[i++] = r * 9 + c;
        }
        return out;
    }

    private Inventory frame(Holder holder, String title,
                            String headerMaterial, String headerName,
                            String backTo, String... headerLore) {
        Inventory inv = Bukkit.createInventory(holder, SIZE,
                io.github.ik4w4.lotus.core.util.Text.color(title));
        holder.inventory = inv;
        ItemStack border = new ItemBuilder(Material.BLACK_STAINED_GLASS_PANE)
                .name(" ").build();
        ItemStack inner = new ItemBuilder(Material.GRAY_STAINED_GLASS_PANE)
                .name(" ").build();
        ItemStack corner = new ItemBuilder(Material.PURPLE_STAINED_GLASS_PANE)
                .name(" ").build();
        for (int slot = 0; slot < SIZE; slot++) {
            int row = slot / 9, col = slot % 9;
            inv.setItem(slot, row == 0 || row == 5 || col == 0 || col == 8
                    ? border : inner);
        }
        inv.setItem(0, corner);
        inv.setItem(8, corner);
        inv.setItem(HEADER_SLOT, ItemBuilder.of(headerMaterial)
                .name(headerName).lore(headerLore).build());
        inv.setItem(BACK_SLOT, new ItemBuilder(Material.ARROW)
                .name(GuiNavigation.backName(backTo))
                .lore(GuiNavigation.backLore()).build());
        inv.setItem(CLOSE_SLOT, new ItemBuilder(Material.BARRIER)
                .name(GuiNavigation.closeName())
                .lore(GuiNavigation.closeLore()).build());
        return inv;
    }

    public void open(Player player) {
        Holder holder = new Holder();
        holder.page = Page.SETUP;
        String current = presets.currentProfile();
        Inventory inv = frame(holder, "&d&l✦ Lotus Setup ✦",
                "ENCHANTED_BOOK", "&d&l✦ Lotus Setup ✦", "Menu",
                MenuLayout.setupHeaderLore(current)
                        .toArray(new String[0]));
        for (int i = 0; i < ServerProfile.ALL.length; i++) {
            ServerProfile profile = ServerProfile.ALL[i];
            boolean active = profile.id.equals(current);
            // Exact count: systems on installed modules only.
            int systems = 0;
            for (java.util.Map.Entry<String,
                    java.util.Map<String, Boolean>> e
                    : profile.features.entrySet()) {
                Plugin module = Bukkit.getPluginManager()
                        .getPlugin(e.getKey());
                if (module != null && module.isEnabled()) {
                    systems += e.getValue().size();
                }
            }
            ItemBuilder card = ItemBuilder.of(MATERIALS[i])
                    .name(COLORS[i] + "&l" + profile.displayName)
                    .lore(MenuLayout.profileCardLore(
                            profile.descriptionLines(),
                            profile.difficulty,
                            profile.toggleCount() == 0
                                    ? -1 : systems,
                            active));
            if (active) card.glow();
            inv.setItem(SLOTS[i], card.build());
        }
        inv.setItem(DIFFICULTY_SLOT, ItemBuilder.of("IRON_SWORD")
                .name("&e&lDifficulty: &f"
                        + plugin.coreConfig().difficulty.preset)
                .lore(MenuLayout.setupDifficultyLore(
                        plugin.coreConfig().difficulty.preset))
                .build());
        inv.setItem(FEATURES_SLOT, ItemBuilder.of("REDSTONE_TORCH")
                .name("&e&lFeature Toggles")
                .lore(MenuLayout.featureTogglesCardLore())
                .build());
        inv.setItem(ADMIN_SLOT, ItemBuilder.of("COMMAND_BLOCK")
                .name("&c&lAdmin Hub")
                .lore(MenuLayout.adminHubCardLore())
                .build());
        inv.setItem(49, new ItemBuilder(Material.BOOK)
                .name("&e&lLegend")
                .lore(MenuLayout.setupLegendLore())
                .build());
        player.openInventory(inv);
    }

    /** Every installed module's features, module order, file order.
     *  Paper per-module config files only exist for installed
     *  modules; the mod suite config lists all (deliberate). */
    private List<String[]> allFeatures() {
        List<String[]> out = new ArrayList<String[]>();
        for (String[] pair : CONFIG_MODULES) {
            Plugin module = Bukkit.getPluginManager().getPlugin(pair[1]);
            if (module == null || !module.isEnabled()) continue;
            for (String feature : presets.featuresOf(pair[1]).keySet()) {
                out.add(new String[]{pair[1], feature});
            }
        }
        return out;
    }

    public void openFeatures(Player player, int page) {
        List<String[]> feats = allFeatures();
        int pages = Math.max(1,
                (feats.size() + FEATURES_PER_PAGE - 1)
                        / FEATURES_PER_PAGE);
        page = Math.max(0, Math.min(page, pages - 1));
        Holder holder = new Holder();
        holder.page = Page.FEATURES;
        holder.featurePage = page;
        Inventory inv = frame(holder, "&d&l✦ Feature Toggles ✦",
                "REDSTONE_TORCH", "&d&l✦ Feature Toggles ✦", "Setup",
                MenuLayout.featuresHeaderLore(
                        presets.currentProfile())
                        .toArray(new String[0]));
        int from = page * FEATURES_PER_PAGE;
        int count = Math.min(FEATURES_PER_PAGE, feats.size() - from);
        int[] slots = grid(Math.max(0, count));
        Map<String, Map<String, Boolean>> cache =
                new java.util.HashMap<String, Map<String, Boolean>>();
        for (int i = 0; i < slots.length; i++) {
            String[] row = feats.get(from + i);
            holder.featureRows.add(row);
            Map<String, Boolean> values = cache.get(row[0]);
            if (values == null) {
                values = presets.featuresOf(row[0]);
                cache.put(row[0], values);
            }
            boolean on = Boolean.TRUE.equals(values.get(row[1]));
            inv.setItem(slots[i], ItemBuilder
                    .of(on ? "LIME_DYE" : "GRAY_DYE")
                    .name((on ? "&a&l" : "&c&l") + row[1])
                    .lore(MenuLayout.featureLore(row[0], on))
                    .build());
        }
        inv.setItem(47, page > 0
                ? new ItemBuilder(Material.ARROW)
                        .name("&e◀ Previous Page")
                        .lore("&e▶ Click for the previous page").build()
                : new ItemBuilder(Material.GRAY_STAINED_GLASS_PANE)
                        .name("&7◀ Previous Page")
                        .lore("&7First page").build());
        inv.setItem(49, new ItemBuilder(Material.BOOK)
                .amount(page + 1)
                .name("&ePage " + (page + 1) + " &7/ " + pages)
                .build());
        inv.setItem(51, page < pages - 1
                ? ItemBuilder.of("SPECTRAL_ARROW")
                        .name("&eNext Page ▶")
                        .lore("&e▶ Click for the next page").build()
                : new ItemBuilder(Material.GRAY_STAINED_GLASS_PANE)
                        .name("&7Next Page ▶")
                        .lore("&7Last page").build());
        player.openInventory(inv);
    }

    public void openAdminHub(Player player) {
        Holder holder = new Holder();
        holder.page = Page.ADMIN;
        Inventory inv = frame(holder, "&c&l✦ Lotus Admin ✦",
                "COMMAND_BLOCK", "&c&l✦ Lotus Admin ✦", "Menu",
                MenuLayout.adminHeaderLore(presets.currentProfile(),
                        plugin.coreConfig().difficulty.preset)
                        .toArray(new String[0]));
        int[] slots = grid(MenuLayout.ADMIN_CARDS.length);
        for (int i = 0; i < MenuLayout.ADMIN_CARDS.length; i++) {
            String[] card = MenuLayout.ADMIN_CARDS[i];
            inv.setItem(slots[i], ItemBuilder.of(card[0])
                    .name(card[1])
                    .lore(MenuLayout.adminCardLore(card))
                    .build());
        }
        player.openInventory(inv);
    }

    private boolean admin(Player player) {
        if (player.hasPermission(plugin.coreConfig().permissionAdmin)) {
            return true;
        }
        messages.send(player, "no-permission");
        player.closeInventory();
        return false;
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
        if (!(event.getWhoClicked() instanceof Player)
                || event.getRawSlot() >= event.getInventory().getSize()) {
            return;
        }
        Player player = (Player) event.getWhoClicked();
        Holder holder = (Holder) event.getInventory().getHolder();
        int slot = event.getRawSlot();
        boolean right = event.getClick()
                == org.bukkit.event.inventory.ClickType.RIGHT;
        if (slot == CLOSE_SLOT) {
            player.closeInventory();
            return;
        }
        if (slot == BACK_SLOT) {
            if (holder.page == Page.FEATURES) open(player);
            else GuiNavigation.openMenu(player);
            return;
        }
        if (holder.page == Page.FEATURES) {
            clickFeatures(player, holder, slot);
            return;
        }
        if (holder.page == Page.ADMIN) {
            clickAdmin(player, slot);
            return;
        }
        if (slot == DIFFICULTY_SLOT) {
            if (!admin(player)) return;
            cycleDifficulty(player, right ? -1 : 1);
            return;
        }
        if (slot == FEATURES_SLOT) {
            if (admin(player)) openFeatures(player, 0);
            return;
        }
        if (slot == ADMIN_SLOT) {
            if (admin(player)) openAdminHub(player);
            return;
        }
        for (int i = 0; i < SLOTS.length; i++) {
            if (slot != SLOTS[i]) continue;
            if (!admin(player)) return;
            ServerProfile profile = ServerProfile.ALL[i];
            if (profile.id.equals(presets.currentProfile())) return;
            PresetService.Result result = presets.apply(profile);
            player.closeInventory();
            if (result == null || (!result.cancelled && !result.ok()
                    && result.modulesWritten == 0)) {
                messages.send(player, "preset-failed", "preset", profile.id);
            } else if (result.cancelled) {
                messages.send(player, "preset-cancelled", "preset", profile.id);
            } else if (result.ok()) {
                player.playSound(player.getLocation(),
                        Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.2f);
                messages.send(player, "preset-applied",
                        "preset", profile.displayName,
                        "modules", Integer.toString(result.modulesWritten),
                        "toggles", Integer.toString(result.togglesWritten));
            } else {
                List<String> failed =
                        new ArrayList<String>(result.failedModules);
                for (String name : result.reloadFailedModules) {
                    if (!failed.contains(name)) failed.add(name);
                }
                messages.send(player, "preset-partial",
                        "preset", profile.displayName,
                        "modules", Integer.toString(result.modulesWritten),
                        "toggles", Integer.toString(result.togglesWritten),
                        "failed", joinNames(failed));
            }
            if (result != null && !result.skippedModules.isEmpty()) {
                messages.send(player, "preset-skipped",
                        "modules", joinNames(result.skippedModules));
            }
            if (result != null && result.togglesVetoed > 0) {
                messages.send(player, "preset-vetoed",
                        "vetoed", Integer.toString(result.togglesVetoed));
            }
            return;
        }
    }

    /** Cycle through the command path: one write/reload/mark. */
    private void cycleDifficulty(Player player, int step) {
        String cur = plugin.coreConfig().difficulty.preset;
        int idx = -1;
        for (int i = 0; i < DIFFICULTIES.length; i++) {
            if (DIFFICULTIES[i].equals(cur)) idx = i;
        }
        if (idx < 0) idx = 2;
        String next = DIFFICULTIES[Math.floorMod(
                idx + step, DIFFICULTIES.length)];
        player.performCommand("lotus difficulty " + next);
        open(player);
    }

    private void clickFeatures(Player player, Holder holder, int slot) {
        int page = holder.featurePage;
        if (slot == 47 && page > 0) {
            openFeatures(player, page - 1);
            return;
        }
        if (slot == 51) {
            openFeatures(player, page + 1);
            return;
        }
        int[] slots = grid(holder.featureRows.size());
        for (int i = 0; i < slots.length; i++) {
            if (slot != slots[i]) continue;
            if (!admin(player)) return;
            String[] row = holder.featureRows.get(i);
            boolean on = !Boolean.TRUE.equals(
                    presets.featuresOf(row[0]).get(row[1]));
            String outcome = presets.setFeature(row[0], row[1], on);
            if ("ok".equals(outcome)) {
                messages.send(player, "features-set", "module", row[0],
                        "feature", row[1],
                        "state", on ? "&aon" : "&coff");
            } else {
                messages.send(player, "features-failed", "module", row[0],
                        "feature", row[1], "reason", outcome);
            }
            openFeatures(player, page);
            return;
        }
    }

    private void clickAdmin(Player player, int slot) {
        int[] slots = grid(MenuLayout.ADMIN_CARDS.length);
        for (int i = 0; i < slots.length; i++) {
            if (slot != slots[i]) continue;
            if (!admin(player)) return;
            String command = MenuLayout.ADMIN_CARDS[i][2];
            if ("lotus setup".equals(command)) {
                open(player);
                return;
            }
            if ("lotus features".equals(command)) {
                openFeatures(player, 0);
                return;
            }
            player.closeInventory();
            player.performCommand(command);
            return;
        }
    }

    private static String joinNames(List<String> names) {
        StringBuilder out = new StringBuilder();
        for (String name : names) {
            if (out.length() > 0) out.append(", ");
            out.append(name);
        }
        return out.toString();
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }
}
