package io.github.ik4w4.lotus.core.api;

import io.github.ik4w4.lotus.core.data.PlayerStore;
import io.github.ik4w4.lotus.core.economy.EconomyService;
import io.github.ik4w4.lotus.core.level.LevelService;

import java.util.Collections;
import java.util.List;

/**
 * Static facade over {@link LotusCoreApi} for addons that prefer
 * one-liners over holding the instance:
 *
 *   if (LotusAPI.isAvailable()) {
 *       LotusAPI.economy().addCoins(uuid, 100, "my-addon-reward");
 *   }
 *
 * The instance itself is also in Bukkit's ServicesManager while
 * LotusCore is enabled:
 *   LotusCoreApi api = Bukkit.getServicesManager().load(LotusCoreApi.class);
 *
 * Versioning: {@link #API_VERSION} is the contract version. The major
 * part only changes on a breaking API change; addons compiled against
 * an older minor keep working. Check it in onEnable if you use newer
 * methods, and declare {@code depend: [LotusCore]} in plugin.yml so
 * load order is guaranteed. Full guide: docs/API.md.
 */
public final class LotusAPI {

    /** API contract version, "major.minor". */
    public static final String API_VERSION = "1.1";

    /** Breaking-change counter; compare before using newer methods. */
    public static final int API_VERSION_MAJOR = 1;

    private LotusAPI() {
    }

    /** The live API instance, or null when LotusCore is not enabled. */
    public static LotusCoreApi get() {
        return LotusCoreApi.get();
    }

    /** True when LotusCore is enabled and the API can be used. */
    public static boolean isAvailable() {
        return LotusCoreApi.get() != null;
    }

    private static LotusCoreApi require() {
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null) {
            throw new IllegalStateException(
                    "LotusCore is not enabled; check LotusAPI.isAvailable() "
                    + "or declare depend: [LotusCore] in plugin.yml");
        }
        return api;
    }

    /** Coins economy. Throws IllegalStateException when unavailable. */
    public static EconomyService economy() {
        return require().economy();
    }

    /** Player Level service. Throws IllegalStateException when unavailable. */
    public static LevelService level() {
        return require().level();
    }

    /** Known-player store. Throws IllegalStateException when unavailable. */
    public static PlayerStore players() {
        return require().players();
    }

    /** Current difficulty multipliers; Difficulty.NORMAL when unavailable. */
    public static Difficulty difficulty() {
        LotusCoreApi api = LotusCoreApi.get();
        return api == null ? Difficulty.NORMAL : api.difficulty();
    }

    /** Currency display name; "Coins" when unavailable. */
    public static String currencyName() {
        LotusCoreApi api = LotusCoreApi.get();
        return api == null ? "Coins" : api.currencyName();
    }

    /**
     * Register {@code /lotus <name>}. See
     * {@link LotusCoreApi#registerSubcommand(String, String, LotusSubcommand)}.
     * False when LotusCore is unavailable or the name is taken/invalid.
     */
    public static boolean registerSubcommand(String name, String permission,
                                             LotusSubcommand handler) {
        LotusCoreApi api = LotusCoreApi.get();
        return api != null && api.registerSubcommand(name, permission, handler);
    }

    /**
     * Owner-aware register. See
     * {@link LotusCoreApi#registerSubcommandOwned(String, String,
     * String, LotusSubcommand)}.
     */
    public static boolean registerSubcommand(String owner, String name,
                                             String permission,
                                             LotusSubcommand handler) {
        LotusCoreApi api = LotusCoreApi.get();
        return api != null && api.registerSubcommandOwned(owner, name,
                permission, handler);
    }

    /** Owner-aware unregister; false when unavailable/not yours. */
    public static boolean unregisterSubcommand(String owner, String name) {
        LotusCoreApi api = LotusCoreApi.get();
        return api != null && api.unregisterSubcommand(owner, name);
    }

    /**
     * Announce a module/addon for /lotus version. False when
     * LotusCore is unavailable or the name is blank.
     */
    public static boolean registerModule(String name, String version) {
        LotusCoreApi api = LotusCoreApi.get();
        return api != null && api.registerModule(name, version);
    }

    /** Registered modules; empty when LotusCore is unavailable. */
    public static List<LotusCoreApi.ModuleInfo> modules() {
        LotusCoreApi api = LotusCoreApi.get();
        return api == null ? Collections.<LotusCoreApi.ModuleInfo>emptyList()
                : api.modules();
    }

    /** Current server profile id; "custom" when unavailable. */
    public static String profile() {
        LotusCoreApi api = LotusCoreApi.get();
        return api == null ? "custom" : api.profile();
    }

    /** Add a card to /lotus menu. See LotusCoreApi.registerMenuCard. */
    public static boolean registerMenuCard(String id, String material,
                                           String name, List<String> lore,
                                           String command) {
        LotusCoreApi api = LotusCoreApi.get();
        return api != null
                && api.registerMenuCard(id, material, name, lore, command);
    }

    /** Owner-defined item (custom-items.yml), or null. */
    public static org.bukkit.inventory.ItemStack customItem(String id) {
        LotusCoreApi api = LotusCoreApi.get();
        return api == null ? null : api.customItem(id);
    }
}
