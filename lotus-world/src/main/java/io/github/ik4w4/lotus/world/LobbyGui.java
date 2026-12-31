package io.github.ik4w4.lotus.world;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * /lotus lobby setup - admin setup wizard (54 slots, Lotus GUI frame:
 * black border, gray inner, purple corners 0/8, header slot 4, Back
 * arrow 45 - sub-pages to main, main to the /lotus menu - info book
 * 49 and Close barrier 53; docs/GUI-STANDARD.md). Confirm page has
 * one Generate button at 22 (Back 45 cancels to main); settings pages are
 * dense grids by design (every toggle one click). Pages: main (template/size/depth/palette, join spawn,
 * particles, generate/backup/undo/export), protection toggles,
 * positions (spawn + NPC set-here/ring), material picker (role +
 * config gui-materials), hologram (toggle/offset/spacing/lines; click
 * a line and type the new text in chat). Every change writes
 * config.yml comment-preservingly and live-reloads; generation asks
 * on a confirm page first and snapshots the region before placing.
 */
public final class LobbyGui {
    private final LotusWorldPlugin plugin;
    private final Map<UUID, Prompt> prompts =
            new ConcurrentHashMap<UUID, Prompt>();
    /** Opened-from-menu flag per player, kept across wizard pages. */
    private final Map<UUID, Boolean> origins =
            new ConcurrentHashMap<UUID, Boolean>();

    public LobbyGui(LotusWorldPlugin plugin) { this.plugin = plugin; }

    enum Page { MAIN, PROTECTION, POSITIONS, MATERIALS, HOLOGRAM, CONFIRM }

    static final class Holder implements InventoryHolder {
        Page page;
        String role = "surface";
        boolean fromMenu;
        Inventory inventory;
        final Map<Integer, String> actions = new HashMap<Integer, String>();
        public Inventory getInventory() { return inventory; }
    }

    private static final class Prompt {
        final int lineIndex; // -1 = append new line
        final long expiresAt;
        Prompt(int lineIndex, long expiresAt) {
            this.lineIndex = lineIndex; this.expiresAt = expiresAt;
        }
    }

    /** Top-level open: consumes the menu-origin token, if any. */
    public void open(Player p) {
        origins.put(p.getUniqueId(), Boolean.valueOf(
                LotusRouter.consumeMenuOrigin(p)));
        open(p, Page.MAIN, "surface");
    }

    void open(Player p, Page page, String role) {
        Holder holder = new Holder();
        holder.page = page;
        holder.role = role;
        Boolean fromMenu = origins.get(p.getUniqueId());
        holder.fromMenu = fromMenu != null && fromMenu.booleanValue();
        holder.inventory = Bukkit.createInventory(holder, 54,
                WorldMath.colorize(title(page)));
        render(p, holder);
        p.openInventory(holder.inventory);
        plugin.playSound(p, "lobby-setup");
    }

    private String title(Page page) {
        switch (page) {
            case PROTECTION: return "&d&l\u2726 Lobby Protection";
            case POSITIONS: return "&d&l\u2726 Lobby Positions";
            case MATERIALS: return "&d&l\u2726 Lobby Materials";
            case HOLOGRAM: return "&d&l\u2726 Lobby Floating Text";
            case CONFIRM: return "&c&l\u2726 Generate Lobby?";
            default: return "&d&l\u2726 Lobby Setup";
        }
    }

    // ---- rendering ----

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

    /**
     * Pretty display form of a raw config id / material name.
     * Shared with the mod via WorldMath.Lore so both platforms
     * name the same card the same way.
     */
    static String pretty(String raw) {
        return WorldMath.Lore.pretty(raw);
    }

    /** Card from shared lore lines (WorldMath.Lore, mod-identical). */
    private ItemStack card(Material material, String name, String[] lore) {
        return item(material, name, lore);
    }

    private void put(Holder holder, int slot, ItemStack stack,
                     String action) {
        holder.inventory.setItem(slot, stack);
        if (action != null) holder.actions.put(slot, action);
    }

    private void frame(Holder holder, String headerName, String... lore) {
        ItemStack black = item(Material.BLACK_STAINED_GLASS_PANE, " ");
        ItemStack gray = item(Material.GRAY_STAINED_GLASS_PANE, " ");
        ItemStack purple = item(Material.PURPLE_STAINED_GLASS_PANE, " ");
        for (int slot = 0; slot < 54; slot++) {
            int row = slot / 9, col = slot % 9;
            boolean border = row == 0 || row == 5 || col == 0 || col == 8;
            holder.inventory.setItem(slot, border ? black : gray);
        }
        for (int corner : new int[]{0, 8}) {
            holder.inventory.setItem(corner, purple);
        }
        holder.inventory.setItem(4, item(Material.NETHER_STAR,
                headerName, lore));
        boolean main = holder.page == Page.MAIN;
        put(holder, LotusRouter.BACK_SLOT, item(Material.ARROW,
                main ? "&e\u2190 Back to Menu"
                        : "&e\u2190 Back to Lobby Setup",
                "&e\u25b6 Click to go back"),
                main ? "menu" : "back");
        holder.inventory.setItem(49, card(Material.BOOK,
                "&e&lLegend", WorldMath.Lore.lobbyLegend()));
        put(holder, LotusRouter.CLOSE_SLOT, item(Material.BARRIER,
                "&c\u2716 Close", "&e\u25b6 Click to close"), "close");
    }

    private Material templateIcon(String template) {
        if (template.equals(LobbyTemplate.FLAT)) return Material.GRASS_BLOCK;
        if (template.equals(LobbyTemplate.PLATFORM)) {
            return Material.STONE_BRICKS;
        }
        if (template.equals(LobbyTemplate.NONE)) return Material.BARRIER;
        return Material.END_STONE;
    }

    private void render(Player p, Holder holder) {
        WorldConfig cfg = plugin.cfg;
        holder.actions.clear();
        switch (holder.page) {
            case PROTECTION: renderProtection(holder); return;
            case POSITIONS: renderPositions(holder); return;
            case MATERIALS: renderMaterials(holder); return;
            case HOLOGRAM: renderHologram(holder); return;
            case CONFIRM: renderConfirm(holder); return;
            default: break;
        }
        boolean spawnSet = plugin.lobbyLocation() != null;
        frame(holder, "&d&lLobby Setup",
                WorldMath.Lore.lobbyHeaderMain(spawnSet));
        put(holder, 10, card(templateIcon(cfg.templateType),
                WorldMath.Lore.titleTemplate(pretty(cfg.templateType)),
                WorldMath.Lore.templateCard()),
                "template");
        ItemStack size = card(Material.COMPASS,
                WorldMath.Lore.titleSize(cfg.templateSize),
                WorldMath.Lore.sizeCard(LobbyTemplate.count(
                        cfg.templateType, cfg.templateSize,
                        cfg.templateDepth)));
        size.setAmount(Math.max(1, Math.min(64, cfg.templateSize)));
        put(holder, 11, size, "size");
        put(holder, 12, card(Material.LADDER,
                WorldMath.Lore.titleDepth(cfg.templateDepth),
                WorldMath.Lore.depthCard()), "depth");
        put(holder, 13, card(Material.PAINTING,
                WorldMath.Lore.titlePalette(pretty(cfg.templatePalette)),
                WorldMath.Lore.paletteCard(
                        pretty(cfg.templateMaterials.get("surface")),
                        pretty(cfg.templateMaterials.get("trim")))),
                "palette");
        put(holder, 14, card(Material.BRICKS, "&e&lMaterials",
                WorldMath.Lore.materialsCard()), "page:materials");
        put(holder, 15, card(Material.SHIELD, "&e&lProtection",
                WorldMath.Lore.protectionCard(cfg.lobbyRadius)),
                "page:protection");
        put(holder, 16, card(Material.ENDER_PEARL, "&e&lPositions",
                WorldMath.Lore.positionsCard()),
                "page:positions");
        put(holder, 19, card(cfg.joinToLobby
                        ? Material.LIME_DYE : Material.GRAY_DYE,
                "&e&lJoin at lobby",
                WorldMath.Lore.joinSpawnCard(cfg.joinToLobby)),
                "join-spawn");
        put(holder, 20, card(Material.NAME_TAG,
                WorldMath.Lore.titleHologram(cfg.hologramEnabled),
                WorldMath.Lore.hologramCard(cfg.hologramLines.size())),
                "page:hologram");
        put(holder, 21, card(cfg.particlesEnabled
                        ? Material.LIME_DYE : Material.GRAY_DYE,
                "&e&lParticles",
                WorldMath.Lore.particlesCard(cfg.particlesEnabled,
                        pretty(cfg.particlesType))),
                "particles");
        put(holder, 22, card(Material.TNT, "&a&lGenerate here",
                WorldMath.Lore.generateCard(pretty(cfg.templateType),
                        LobbyTemplate.count(cfg.templateType,
                                cfg.templateSize, cfg.templateDepth))),
                "page:confirm");
        put(holder, 23, card(Material.CHEST, "&e&lBack up region",
                WorldMath.Lore.backupCard()), "backup");
        String latest = plugin.lobbyManager.latestBackupName();
        put(holder, 24, card(Material.CLOCK, "&e&lUndo",
                WorldMath.Lore.undoCard(latest != null)), "undo");
        put(holder, 25, card(Material.FILLED_MAP, "&e&lExport lobby",
                WorldMath.Lore.exportCard()), "export");
        put(holder, 31, card(Material.PAPER, "&e&lLobby info",
                WorldMath.Lore.infoCard()), "info");
    }

    private void renderProtection(Holder holder) {
        frame(holder, "&d&lLobby Protection",
                WorldMath.Lore.lobbyHeaderProtection(
                        plugin.cfg.lobbyRadius));
        String[] keys = {"break", "place", "pvp", "hunger",
                "interact", "bucket", "mob-damage", "fall-damage",
                "environment-damage", "explosions", "pistons", "fluid",
                "fire", "mob-spawn", "item-drop", "item-pickup"};
        int[] slots = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23,
                24, 25, 28, 29};
        for (int i = 0; i < keys.length; i++) {
            boolean on = plugin.lobbyManager.protectionValue(keys[i]);
            put(holder, slots[i], card(
                    on ? Material.LIME_DYE : Material.GRAY_DYE,
                    WorldMath.Lore.protectionTitle(keys[i]),
                    WorldMath.Lore.protectionToggle(keys[i], on)),
                    "protection:" + keys[i]);
        }
    }

    private void renderPositions(Holder holder) {
        WorldConfig cfg = plugin.cfg;
        boolean spawnSet = plugin.lobbyLocation() != null;
        frame(holder, "&d&lLobby Positions",
                WorldMath.Lore.lobbyHeaderPositions(spawnSet));
        put(holder, 10, card(Material.ENDER_PEARL, "&a&lSet spawn here",
                WorldMath.Lore.setSpawnCard()), "set-spawn");
        List<String> types = plugin.lobbyManager.ringTypes();
        put(holder, 11, card(Material.ARMOR_STAND, "&e&lCharacter ring",
                WorldMath.Lore.ringCard(types.size(), cfg.npcRingRadius)),
                "npc-ring");
        int[] slots = {19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32,
                33, 34};
        for (int i = 0; i < types.size() && i < slots.length; i++) {
            String type = types.get(i);
            boolean placed = cfg.lobbyNpcPositions.containsKey(type)
                    || plugin.lobbyManager.firstNpcOfType(type) != null;
            put(holder, slots[i], card(Material.ARMOR_STAND,
                    WorldMath.Lore.titleCharacter(pretty(type)),
                    WorldMath.Lore.characterCard(placed)),
                    "npc:" + type);
        }
    }

    private void renderMaterials(Holder holder) {
        WorldConfig cfg = plugin.cfg;
        frame(holder, "&d&lLobby Materials",
                WorldMath.Lore.lobbyHeaderMaterials(pretty(holder.role),
                        pretty(cfg.templateMaterials.get(holder.role))));
        int[] roleSlots = {10, 11, 12, 13, 14, 15};
        for (int i = 0; i < LobbyTemplate.ROLES.size(); i++) {
            String role = LobbyTemplate.ROLES.get(i);
            Material icon = Material.matchMaterial(
                    cfg.templateMaterials.get(role));
            put(holder, roleSlots[i], card(
                    icon == null || !icon.isItem()
                            ? Material.STONE : icon,
                    WorldMath.Lore.titleRole(pretty(role),
                            role.equals(holder.role)),
                    WorldMath.Lore.roleCard(
                            pretty(cfg.templateMaterials.get(role)))),
                    "role:" + role);
        }
        int[] slots = {19, 20, 21, 22, 23, 24, 25, 28, 29, 30, 31, 32,
                33, 34, 37, 38, 39, 40, 41, 42, 43};
        for (int i = 0; i < cfg.guiMaterials.size() && i < slots.length; i++) {
            String name = cfg.guiMaterials.get(i);
            Material mat = Material.matchMaterial(name);
            if (mat == null || !mat.isItem()) continue;
            put(holder, slots[i], card(mat,
                    WorldMath.Lore.titleMaterial(pretty(name)),
                    WorldMath.Lore.materialCard(pretty(holder.role))),
                    "material:" + name);
        }
    }

    private void renderHologram(Holder holder) {
        WorldConfig cfg = plugin.cfg;
        frame(holder, "&d&lLobby Floating Text",
                WorldMath.Lore.lobbyHeaderHologram());
        put(holder, 10, card(cfg.hologramEnabled
                        ? Material.LIME_DYE : Material.GRAY_DYE,
                "&e&lFloating text",
                WorldMath.Lore.hologramToggleCard(cfg.hologramEnabled)),
                "hologram-toggle");
        put(holder, 11, card(Material.LADDER,
                WorldMath.Lore.titleHeight(cfg.hologramOffsetY),
                WorldMath.Lore.heightCard()),
                "hologram-offset");
        put(holder, 12, card(Material.STICK,
                WorldMath.Lore.titleSpacing(cfg.hologramSpacing),
                WorldMath.Lore.spacingCard()),
                "hologram-spacing");
        put(holder, 13, card(Material.PAPER, "&a&lAdd line",
                WorldMath.Lore.addLineCard(cfg.hologramMaxLines)),
                "hologram-add");
        put(holder, 14, card(Material.NAME_TAG, "&e&lRespawn text",
                WorldMath.Lore.respawnTextCard()),
                "hologram-refresh");
        int[] slots = {19, 20, 21, 22, 23, 24, 25, 28};
        for (int i = 0; i < cfg.hologramLines.size()
                && i < slots.length; i++) {
            put(holder, slots[i], card(Material.PAPER,
                    "&e&lLine " + (i + 1),
                    WorldMath.Lore.lineCard(cfg.hologramLines.get(i))),
                    "hologram-line:" + i);
        }
    }

    private void renderConfirm(Holder holder) {
        WorldConfig cfg = plugin.cfg;
        int count = LobbyTemplate.count(cfg.templateType,
                cfg.templateSize, cfg.templateDepth);
        frame(holder, "&c&lGenerate Lobby?",
                WorldMath.Lore.lobbyHeaderConfirm(count,
                        cfg.templateMaxBlocks));
        put(holder, 22, card(Material.LIME_CONCRETE, "&a&lGenerate",
                WorldMath.Lore.confirmGenerateCard(
                        pretty(cfg.templateType), cfg.templateSize,
                        cfg.templateDepth, pretty(cfg.templatePalette),
                        count, true)), "generate");
    }

    // ---- clicks ----

    public boolean isWizard(Inventory inventory) {
        return inventory != null
                && inventory.getHolder() instanceof Holder;
    }

    public void onClick(InventoryClickEvent event) {
        if (!isWizard(event.getInventory())) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player p = (Player) event.getWhoClicked();
        if (!p.hasPermission("lotus.world.admin")) {
            p.closeInventory();
            plugin.sendMessage(p, "no-permission");
            return;
        }
        // Plain + shift left/right only: double/middle/number-key/
        // drop/swap must never toggle twice or generate by accident.
        org.bukkit.event.inventory.ClickType click = event.getClick();
        if (click != org.bukkit.event.inventory.ClickType.LEFT
                && click != org.bukkit.event.inventory.ClickType.RIGHT
                && click != org.bukkit.event.inventory.ClickType.SHIFT_LEFT
                && click
                        != org.bukkit.event.inventory.ClickType.SHIFT_RIGHT) {
            return;
        }
        Holder holder = (Holder) event.getInventory().getHolder();
        String action = holder.actions.get(event.getRawSlot());
        if (action == null) return;
        boolean right = event.isRightClick();
        int step = (event.isShiftClick() ? 5 : 1) * (right ? 1 : -1);
        WorldConfig cfg = plugin.cfg;
        LobbyManager manager = plugin.lobbyManager;
        plugin.playSound(p, "lobby-setup");

        if (action.equals("close")) {
            origins.remove(p.getUniqueId());
            p.closeInventory();
            return;
        }
        if (action.equals("menu")) {
            origins.remove(p.getUniqueId());
            LotusRouter.openMenu(p);
            return;
        }
        if (action.equals("back")) { open(p, Page.MAIN, holder.role); return; }
        if (action.startsWith("page:")) {
            String page = action.substring("page:".length());
            if (page.equals("hologram") && right) {
                manager.applyEdit(p, LobbyManager.Edit.bool(
                        !cfg.hologramEnabled, "lobby", "hologram",
                        "enabled"));
                open(p, Page.MAIN, holder.role);
                return;
            }
            open(p, Page.valueOf(page.toUpperCase(Locale.ROOT)),
                    holder.role);
            return;
        }
        if (action.equals("template")) {
            String next = LobbyTemplate.cycle(LobbyTemplate.TEMPLATES,
                    cfg.templateType, right ? -1 : 1);
            manager.applyEdit(p, LobbyManager.Edit.quoted(next,
                    "lobby", "template", "type"));
            open(p, Page.MAIN, holder.role);
            return;
        }
        if (action.equals("palette")) {
            String next = LobbyTemplate.cycle(cfg.paletteNames,
                    cfg.templatePalette, right ? -1 : 1);
            manager.applyEdit(p, LobbyManager.Edit.quoted(next,
                    "lobby", "template", "palette"));
            open(p, Page.MAIN, holder.role);
            return;
        }
        if (action.equals("size")) {
            int size = LobbyTemplate.clamp(cfg.templateSize + step,
                    cfg.templateMinSize, cfg.templateMaxSize);
            manager.applyEdit(p, LobbyManager.Edit.number(size,
                    "lobby", "template", "size"));
            open(p, Page.MAIN, holder.role);
            return;
        }
        if (action.equals("depth")) {
            int depth = LobbyTemplate.clamp(cfg.templateDepth + step,
                    1, cfg.templateMaxDepth);
            manager.applyEdit(p, LobbyManager.Edit.number(depth,
                    "lobby", "template", "depth"));
            open(p, Page.MAIN, holder.role);
            return;
        }
        if (action.equals("join-spawn")) {
            manager.applyEdit(p, LobbyManager.Edit.bool(!cfg.joinToLobby,
                    "lobby", "join-to-lobby"));
            open(p, holder.page, holder.role);
            return;
        }
        if (action.equals("particles")) {
            manager.applyEdit(p, LobbyManager.Edit.bool(
                    !cfg.particlesEnabled, "lobby", "particles", "enabled"));
            open(p, Page.MAIN, holder.role);
            return;
        }
        if (action.startsWith("protection:")) {
            String key = action.substring("protection:".length());
            manager.setProtection(p, key, !manager.protectionValue(key));
            open(p, Page.PROTECTION, holder.role);
            return;
        }
        if (action.equals("set-spawn")) {
            manager.setSpawn(p, p.getLocation());
            plugin.sendMessage(p, "lobby.spawn-set");
            open(p, Page.POSITIONS, holder.role);
            return;
        }
        if (action.equals("npc-ring")) {
            manager.npcRing(p);
            open(p, Page.POSITIONS, holder.role);
            return;
        }
        if (action.startsWith("npc:")) {
            String type = action.substring("npc:".length());
            if (right) {
                manager.clearNpcPosition(p, type);
                plugin.sendMessage(p, "lobby.npc-position-cleared",
                        "type", type);
            } else {
                manager.setNpcPosition(p, type, p.getLocation());
                plugin.sendMessage(p, "lobby.npc-position-set",
                        "type", type);
            }
            open(p, Page.POSITIONS, holder.role);
            return;
        }
        if (action.startsWith("role:")) {
            open(p, Page.MATERIALS, action.substring("role:".length()));
            return;
        }
        if (action.startsWith("material:")) {
            manager.setMaterial(p, holder.role,
                    action.substring("material:".length()));
            open(p, Page.MATERIALS, holder.role);
            return;
        }
        if (action.equals("hologram-toggle")) {
            manager.applyEdit(p, LobbyManager.Edit.bool(
                    !cfg.hologramEnabled, "lobby", "hologram", "enabled"));
            open(p, Page.HOLOGRAM, holder.role);
            return;
        }
        if (action.equals("hologram-offset")) {
            double delta = (event.isShiftClick() ? 0.5 : 0.1)
                    * (right ? 1 : -1);
            double value = Math.round((cfg.hologramOffsetY + delta) * 10)
                    / 10.0;
            value = Math.max(-16, Math.min(64, value));
            manager.applyEdit(p, LobbyManager.Edit.decimal(value,
                    "lobby", "hologram", "offset-y"));
            open(p, Page.HOLOGRAM, holder.role);
            return;
        }
        if (action.equals("hologram-spacing")) {
            double delta = (event.isShiftClick() ? 0.1 : 0.02)
                    * (right ? 1 : -1);
            double value = Math.round((cfg.hologramSpacing + delta) * 100)
                    / 100.0;
            value = Math.max(0.05, Math.min(2, value));
            manager.applyEdit(p, LobbyManager.Edit.decimal(value,
                    "lobby", "hologram", "line-spacing"));
            open(p, Page.HOLOGRAM, holder.role);
            return;
        }
        if (action.equals("hologram-refresh")) {
            manager.refreshHologram();
            if (plugin.lobbyLocation() == null) {
                plugin.sendMessage(p, "lobby.hologram-no-spawn");
            } else {
                plugin.sendMessage(p, "lobby.hologram-refreshed");
            }
            open(p, holder.page, holder.role);
            return;
        }
        if (action.equals("hologram-add")) {
            if (cfg.hologramLines.size() >= cfg.hologramMaxLines) {
                plugin.sendMessage(p, "lobby.hologram-full",
                        "max", String.valueOf(cfg.hologramMaxLines));
                return;
            }
            beginPrompt(p, -1);
            return;
        }
        if (action.startsWith("hologram-line:")) {
            int index = Integer.parseInt(
                    action.substring("hologram-line:".length()));
            if (right) {
                List<String> lines =
                        new ArrayList<String>(cfg.hologramLines);
                if (index < lines.size()) lines.remove(index);
                manager.applyEdit(p, LobbyManager.Edit.stringList(lines,
                        "lobby", "hologram", "lines"));
                plugin.sendMessage(p, "lobby.hologram-line-removed",
                        "line", String.valueOf(index + 1));
                open(p, Page.HOLOGRAM, holder.role);
            } else {
                beginPrompt(p, index);
            }
            return;
        }
        if (action.equals("generate")) {
            p.closeInventory();
            manager.generate(p, cfg.templateType, cfg.templateSize,
                    cfg.templateDepth);
            return;
        }
        if (action.equals("backup")) {
            manager.backupNow(p, null);
            open(p, Page.MAIN, holder.role);
            return;
        }
        if (action.equals("undo")) {
            manager.undo(p, null);
            open(p, Page.MAIN, holder.role);
            return;
        }
        if (action.equals("export")) {
            String name = "lobby-" + new SimpleDateFormat(
                    "yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(new Date());
            manager.exportSchematic(p, name, cfg.templateSize);
            open(p, Page.MAIN, holder.role);
            return;
        }
        if (action.equals("info")) {
            p.closeInventory();
            WorldCommands.lobbyInfo(plugin, p);
            return;
        }
    }

    // ---- chat prompt for hologram lines ----

    private void beginPrompt(Player p, int lineIndex) {
        prompts.put(p.getUniqueId(), new Prompt(lineIndex,
                System.currentTimeMillis() + 60000L));
        p.closeInventory();
        plugin.sendMessage(p, "lobby.gui-prompt-line");
    }

    /**
     * Consume a chat message as hologram text. Called from the async
     * chat event with only the player's UUID (no Bukkit player state
     * is read off-thread; prompts is a ConcurrentHashMap); returns
     * true when the message was a prompt answer (caller cancels the
     * chat event). The player is re-resolved and everything applied
     * on the main thread.
     */
    public boolean handleChat(final UUID uuid, String message) {
        final Prompt prompt = prompts.remove(uuid);
        if (prompt == null) return false;
        final String text = message == null ? "" : message.trim();
        Bukkit.getScheduler().runTask(plugin, new Runnable() {
            public void run() {
                Player p = Bukkit.getPlayer(uuid);
                if (p == null || !p.isOnline()) return;
                if (System.currentTimeMillis() > prompt.expiresAt) {
                    plugin.sendMessage(p, "lobby.gui-prompt-timeout");
                    return;
                }
                if (text.equalsIgnoreCase("cancel")) {
                    plugin.sendMessage(p, "lobby.gui-prompt-cancelled");
                    open(p, Page.HOLOGRAM, "surface");
                    return;
                }
                List<String> lines = new ArrayList<String>(
                        plugin.cfg.hologramLines);
                if (prompt.lineIndex < 0) {
                    if (lines.size() >= plugin.cfg.hologramMaxLines) {
                        plugin.sendMessage(p, "lobby.hologram-full",
                                "max", String.valueOf(
                                        plugin.cfg.hologramMaxLines));
                        return;
                    }
                    lines.add(text);
                    plugin.lobbyManager.applyEdit(p,
                            LobbyManager.Edit.stringList(lines,
                                    "lobby", "hologram", "lines"));
                    plugin.sendMessage(p, "lobby.hologram-line-added",
                            "count", String.valueOf(lines.size()));
                } else {
                    if (prompt.lineIndex >= lines.size()) {
                        plugin.sendMessage(p, "lobby.hologram-missing-line",
                                "line", String.valueOf(
                                        prompt.lineIndex + 1));
                        return;
                    }
                    lines.set(prompt.lineIndex, text);
                    plugin.lobbyManager.applyEdit(p,
                            LobbyManager.Edit.stringList(lines,
                                    "lobby", "hologram", "lines"));
                    plugin.sendMessage(p, "lobby.hologram-line-set",
                            "line", String.valueOf(prompt.lineIndex + 1));
                }
                open(p, Page.HOLOGRAM, "surface");
            }
        });
        return true;
    }

    void clearPrompt(UUID uuid) { prompts.remove(uuid); }

    /** Drop expired prompts (cleanup task); timeout is told on answer. */
    void prunePrompts() {
        long now = System.currentTimeMillis();
        for (Map.Entry<UUID, Prompt> e : prompts.entrySet()) {
            if (now > e.getValue().expiresAt + 60000L) {
                prompts.remove(e.getKey());
            }
        }
    }
}
