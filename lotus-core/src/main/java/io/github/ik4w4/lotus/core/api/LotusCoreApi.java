package io.github.ik4w4.lotus.core.api;

import io.github.ik4w4.lotus.core.command.SubcommandRouter;
import io.github.ik4w4.lotus.core.data.PlayerStore;
import io.github.ik4w4.lotus.core.economy.EconomyService;
import io.github.ik4w4.lotus.core.level.LevelService;
import io.github.ik4w4.lotus.core.util.AdventureText;
import io.github.ik4w4.lotus.core.util.BrandedBroadcast;
import io.github.ik4w4.lotus.core.util.Text;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Entry point for Lotus modules and third-party addons:
 *   LotusCoreApi api = LotusCoreApi.get();   // or LotusAPI.get()
 *   api.economy().addCoins(uuid, 100, "quest-reward");
 *   api.level().addLevelXp(uuid, 50, "quest");
 *   long xp = Difficulty.scale(baseXp, api.difficulty().skillXp);
 *   api.registerSubcommand("hello", "lotus.use", handler);
 *   api.registerModule("LotusHello", "1.0.0");
 * Null when LotusCore is not enabled; modules depend on LotusCore in
 * plugin.yml, so inside a Lotus module this is never null at enable time.
 * The same instance is registered in Bukkit's ServicesManager under
 * LotusCoreApi.class (ServicePriority.Normal) while Core is enabled.
 *
 * Balance changes fire io.github.ik4w4.lotus.core.api.event
 * .CoinsChangeEvent (cancellable) before applying; level crossings fire
 * LevelUpEvent once per level. See those classes for the contract, and
 * docs/API.md for the full guide (threading, versioning, examples).
 */
public final class LotusCoreApi {

    /** A registered Lotus module/addon, shown by /lotus version. */
    public static final class ModuleInfo {
        public final String name;
        public final String version;

        ModuleInfo(String name, String version) {
            this.name = name;
            this.version = version;
        }

        @Override
        public String toString() {
            return name + " " + version;
        }
    }

    private static volatile LotusCoreApi instance;

    private final EconomyService economy;
    private final LevelService level;
    private final PlayerStore players;
    private final SubcommandRouter router = new SubcommandRouter();
    private final Map<String, ModuleInfo> modules =
            new LinkedHashMap<String, ModuleInfo>();
    private volatile String currencyName;
    private volatile Difficulty difficulty = Difficulty.NORMAL;
    private volatile String profile = "custom";
    private volatile java.util.function.Function<String, org.bukkit.inventory.ItemStack>
            customItemFactory;
    private final Map<String, MenuCard> menuCards =
            new LinkedHashMap<String, MenuCard>();

    public LotusCoreApi(EconomyService economy, LevelService level,
                        PlayerStore players, String currencyName) {
        this.economy = economy;
        this.level = level;
        this.players = players;
        this.currencyName = currencyName;
    }

    public static LotusCoreApi get() {
        return instance;
    }

    public static void set(LotusCoreApi api) {
        instance = api;
    }

    /** API contract version; same value as LotusAPI.API_VERSION. */
    public String apiVersion() {
        return LotusAPI.API_VERSION;
    }

    public EconomyService economy() {
        return economy;
    }

    public LevelService level() {
        return level;
    }

    public PlayerStore players() {
        return players;
    }

    public String currencyName() {
        return currencyName;
    }

    /** Live reload hook (config economy.currency-name). */
    public void setCurrencyName(String currencyName) {
        this.currencyName = currencyName;
    }

    /**
     * Current difficulty multipliers (config difficulty.*). Never
     * null; Difficulty.NORMAL until LotusCore sets the configured
     * preset at enable. Swapped live on /lotus reload and
     * /lotus difficulty, so read it per use, never cache it.
     */
    public Difficulty difficulty() {
        return difficulty;
    }

    /** Live reload hook; null resets to Difficulty.NORMAL. */
    public void setDifficulty(Difficulty difficulty) {
        this.difficulty = difficulty == null ? Difficulty.NORMAL : difficulty;
    }

    // ---- /lotus subcommand router ----

    /**
     * Register {@code /lotus <name>} - the primary command form for
     * every Lotus feature. {@code permission} is checked by the router
     * before the handler runs and filters help/tab-completion; pass
     * null or "" for a subcommand everyone may run. The handler
     * receives the arguments after the subcommand name.
     *
     * Returns false (registering nothing) on an invalid name, a null
     * handler, or a name already owned by a different subcommand.
     * Ownership: the registering class owns the entry, and only it
     * may replace it (re-registering the same name from the same
     * class replaces the handler, which is what a module reload
     * should do) or unregister it. Register and unregister from the
     * same class, or use the owner-aware overloads with an explicit
     * owner id (your plugin name).
     */
    public boolean registerSubcommand(String name, String permission,
                                      LotusSubcommand handler) {
        return router.register(name, permission, null, null,
                SubcommandRouter.looksAdmin(permission), handler);
    }

    /** registerSubcommand with a help usage line, e.g. "/lotus shop [page]". */
    public boolean registerSubcommand(String name, String permission,
                                      String usage, LotusSubcommand handler) {
        return router.register(name, permission, usage, null,
                SubcommandRouter.looksAdmin(permission), handler);
    }

    /**
     * Full form: usage + one-line description for /lotus help, explicit
     * admin grouping, and extra aliases (also under /lotus, e.g. "info"
     * for "version"). Short top-level commands (/shop) stay the
     * module's own plugin.yml commands; gate them on your own
     * commands.short-aliases-style config if you offer them.
     */
    public boolean registerSubcommand(String name, String permission,
                                      String usage, String description,
                                      boolean admin, LotusSubcommand handler,
                                      String... aliases) {
        return router.register(name, permission, usage, description,
                admin, handler, aliases);
    }

    /**
     * Owner-aware register: {@code owner} (your plugin/module name)
     * owns the entry; only the same owner may replace, unregister
     * or re-permission it. Prefer this over the legacy overloads.
     */
    public boolean registerSubcommand(String owner, String name,
                                      String permission, String usage,
                                      String description, boolean admin,
                                      LotusSubcommand handler,
                                      String... aliases) {
        return router.register(owner, name, permission, usage,
                description, admin, handler, aliases);
    }

    /**
     * Owner-aware register, minimal form. (Not an overload of the
     * 4-arg registerSubcommand(name, permission, usage, handler) -
     * the signatures would collide.)
     */
    public boolean registerSubcommandOwned(String owner, String name,
                                           String permission,
                                           LotusSubcommand handler) {
        return router.register(owner, name, permission, null, null,
                SubcommandRouter.looksAdmin(permission), handler);
    }

    /**
     * Remove a subcommand (module disable). True when one was
     * removed. Only the registering class may remove its entry;
     * another module's name returns false and stays registered.
     */
    public boolean unregisterSubcommand(String name) {
        return router.unregister(name);
    }

    /** Owner-aware unregister; false when absent or not yours. */
    public boolean unregisterSubcommand(String owner, String name) {
        return router.unregister(owner, name);
    }

    /** All registered subcommands in registration (help) order. */
    public List<SubcommandRouter.Entry> subcommands() {
        return router.entries();
    }

    /** The router itself, for advanced use (suggestions, visibility). */
    public SubcommandRouter router() {
        return router;
    }

    // ---- GUI navigation origin (docs/GUI-STANDARD.md) ----

    /** Menu card click: mark that the next GUI opens from the menu. */
    public void markMenuOrigin(UUID player) {
        GuiNavigation.markMenuOrigin(player);
    }

    /**
     * Top-level GUI open: consume the menu-origin token (true once
     * when the menu sent the player here, false for a direct
     * command open). Back/Close behaviour is identical either way.
     */
    public boolean consumeMenuOrigin(UUID player) {
        return GuiNavigation.consumeMenuOrigin(player);
    }

    /** Drop a pending menu-origin token. */
    public void clearMenuOrigin(UUID player) {
        GuiNavigation.clearMenuOrigin(player);
    }

    // ---- branded broadcast ----

    /**
     * Send a branded server announcement to every online player and
     * the console: {@code \u2726 LOTUS \u2726 <message>}, with no vanilla
     * {@code [Server]} / {@code [Rcon]} prefix - the deploy/restart
     * warning path (same output as {@code /lotus broadcast <message>},
     * which is admin/console only; this API call itself is trusted
     * code, so gate it in your handler). '&amp;' colour codes in the
     * message are honoured. Main thread only, like other Bukkit
     * broadcasts. Returns false, sending nothing, for a null/blank
     * message.
     */
    public boolean broadcast(String message) {
        String line = BrandedBroadcast.format(message);
        if (line == null) {
            return false;
        }
        AdventureText.broadcast(Text.color(line));
        return true;
    }

    // ---- module registry ----

    /**
     * Announce a Lotus module/addon so /lotus version can list it.
     * Call once from onEnable with the plugin name and version.
     * Re-registering the same name updates its version. Returns false
     * on a blank name.
     */
    public boolean registerModule(String name, String version) {
        if (name == null || name.trim().isEmpty()) {
            return false;
        }
        String trimmed = name.trim();
        synchronized (modules) {
            modules.put(trimmed.toLowerCase(Locale.ROOT),
                    new ModuleInfo(trimmed,
                            version == null ? "" : version.trim()));
        }
        return true;
    }

    /** Registered modules in registration order. */
    public List<ModuleInfo> modules() {
        synchronized (modules) {
            return Collections.unmodifiableList(
                    new ArrayList<ModuleInfo>(modules.values()));
        }
    }

    /** One registered module by name (case-insensitive), or null. */
    public ModuleInfo module(String name) {
        if (name == null) {
            return null;
        }
        synchronized (modules) {
            return modules.get(name.trim().toLowerCase(Locale.ROOT));
        }
    }

    // ---- server profile + addon menu cards + custom items (API 1.1) ----

    /** A card an addon adds to /lotus menu (free inner slots only). */
    public static final class MenuCard {
        public final String id;
        public final String material;
        public final String name;
        public final List<String> lore;
        /** /lotus subcommand run on click. */
        public final String command;

        MenuCard(String id, String material, String name,
                 List<String> lore, String command) {
            this.id = id;
            this.material = material;
            this.name = name;
            this.lore = lore;
            this.command = command;
        }
    }

    /** Free inner menu slots addon cards may take, in fill order. */
    public static final int[] ADDON_CARD_SLOTS = {28, 34, 37, 39, 41, 43};

    /**
     * Add a card to /lotus menu. First-come slots from
     * ADDON_CARD_SLOTS; returns false when the id is blank/taken,
     * the command is blank, or every addon slot is full.
     * Re-registering the same id replaces its card.
     */
    public boolean registerMenuCard(String id, String material, String name,
                                    List<String> lore, String command) {
        if (id == null || id.trim().isEmpty()
                || command == null || command.trim().isEmpty()) {
            return false;
        }
        String key = id.trim().toLowerCase(Locale.ROOT);
        synchronized (menuCards) {
            if (!menuCards.containsKey(key)
                    && menuCards.size() >= ADDON_CARD_SLOTS.length) {
                return false;
            }
            menuCards.put(key, new MenuCard(key,
                    material == null ? "STONE" : material,
                    name == null ? key : name,
                    lore == null ? Collections.<String>emptyList()
                            : Collections.unmodifiableList(
                                    new ArrayList<String>(lore)),
                    command.trim()));
        }
        return true;
    }

    public boolean unregisterMenuCard(String id) {
        if (id == null) return false;
        synchronized (menuCards) {
            return menuCards.remove(
                    id.trim().toLowerCase(Locale.ROOT)) != null;
        }
    }

    /** Addon menu cards in registration order (slot = ADDON_CARD_SLOTS[i]). */
    public List<MenuCard> menuCards() {
        synchronized (menuCards) {
            return Collections.unmodifiableList(
                    new ArrayList<MenuCard>(menuCards.values()));
        }
    }

    /** Current server profile id (casual/skyblock/hardcore/minimal/custom). */
    public String profile() {
        return profile;
    }

    /** Live reload hook (config profile.current). */
    public void setProfile(String profile) {
        ServerProfile parsed = ServerProfile.byId(profile);
        this.profile = parsed == null ? "custom" : parsed.id;
    }

    /** Core wires its custom-items.yml builder here at enable. */
    public void setCustomItemFactory(
            java.util.function.Function<String,
                    org.bukkit.inventory.ItemStack> factory) {
        this.customItemFactory = factory;
    }

    /** Owner-defined item from custom-items.yml, or null. */
    public org.bukkit.inventory.ItemStack customItem(String id) {
        java.util.function.Function<String,
                org.bukkit.inventory.ItemStack> factory = customItemFactory;
        return factory == null || id == null ? null : factory.apply(id);
    }
}
