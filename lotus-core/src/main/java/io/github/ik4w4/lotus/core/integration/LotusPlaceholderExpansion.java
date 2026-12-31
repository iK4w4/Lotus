package io.github.ik4w4.lotus.core.integration;

import io.github.ik4w4.lotus.core.LotusCorePlugin;
import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.core.util.Text;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * PlaceholderAPI expansion "lotus" (compileOnly against
 * libs/PlaceholderAPI.jar; only instantiated when PlaceholderAPI is
 * installed, so the class never loads without it):
 *
 *   %lotus_coins%            raw balance, e.g. 1234567
 *   %lotus_coins_formatted%  grouped balance, e.g. 1,234,567
 *   %lotus_level%            server Level
 *   %lotus_level_xp%         raw lifetime Level XP
 *   %lotus_level_xp_formatted% grouped lifetime Level XP, e.g. 1,234,567
 *   %lotus_discount%         shop discount percent, e.g. 15 or 1.5
 *
 * Unknown placeholders return null (PlaceholderAPI leaves them as-is).
 * skill_* placeholders delegate by reflection to the LotusSkills plugin
 * method placeholderValue(UUID, String) when present, passing the full
 * parameter string (e.g. "skill_mining_level"); its return value is
 * stringified, null stays null. enchant_* / enchants_held /
 * feather_falling_percent delegate the same way to LotusEnchants. Any
 * other key Core does not own (total_skill, streak, backpack_slots,
 * perks_owned, pet_active, claim_count, home_count, rank, online,
 * ping, world, ...) is offered to LotusSkills, LotusShop and
 * LotusWorld in that order; the first non-null value wins.
 */
public final class LotusPlaceholderExpansion extends PlaceholderExpansion {

    private final LotusCorePlugin plugin;
    private volatile Plugin skillsPlugin;
    private volatile Method skillsMethod;

    public LotusPlaceholderExpansion(LotusCorePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public String getIdentifier() {
        return "lotus";
    }

    @Override
    public String getAuthor() {
        return "iK4w4";
    }

    @Override
    public String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, String params) {
        if (player == null || params == null) {
            return null;
        }
        String key = params.toLowerCase();
        if (key.startsWith("skill_")) {
            return delegateToSkills(player.getUniqueId(), params);
        }
        if (key.startsWith("enchant_") || key.equals("enchants_held")
                || key.equals("feather_falling_percent")) {
            return delegateToModule("LotusEnchants",
                    player.getUniqueId(), params);
        }
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null) {
            return null;
        }
        UUID uuid = player.getUniqueId();
        if (key.equals("profile") || key.equals("preset")) {
            return api.profile();
        }
        if (key.equals("difficulty")) {
            return api.difficulty().preset;
        }
        if (key.equals("coins")) {
            return Long.toString(api.economy().getBalance(uuid));
        }
        if (key.equals("coins_formatted")) {
            return CoinMath.format(api.economy().getBalance(uuid));
        }
        if (key.equals("level")) {
            return Integer.toString(api.level().getLevel(uuid));
        }
        if (key.equals("level_xp")) {
            return Long.toString(api.level().getLevelXp(uuid));
        }
        if (key.equals("level_xp_formatted")) {
            return CoinMath.format(api.level().getLevelXp(uuid));
        }
        if (key.equals("discount")) {
            return Text.trimDecimal(api.level().getDiscountPercent(uuid));
        }
        String value = delegateToSkills(uuid, params);
        if (value != null) {
            return value;
        }
        value = delegateToModule("LotusShop", uuid, params);
        if (value != null) {
            return value;
        }
        value = delegateToModule("LotusChance", uuid, params);
        if (value != null) {
            return value;
        }
        value = delegateToModule("LotusPets", uuid, params);
        if (value != null) {
            return value;
        }
        return delegateToModule("LotusWorld", uuid, params);
    }

    private String delegateToModule(String pluginName, UUID uuid,
                                    String params) {
        try {
            Plugin module = Bukkit.getPluginManager().getPlugin(pluginName);
            if (module == null || !module.isEnabled()) {
                return null;
            }
            Method method = module.getClass().getMethod(
                    "placeholderValue", UUID.class, String.class);
            Object value = method.invoke(module, uuid, params);
            return value == null ? null : String.valueOf(value);
        } catch (Exception e) {
            return null;
        }
    }

    private String delegateToSkills(UUID uuid, String params) {
        try {
            Plugin skills = Bukkit.getPluginManager().getPlugin("LotusSkills");
            if (skills == null || !skills.isEnabled()) {
                return null;
            }
            Method method = skillsMethod;
            if (method == null || skillsPlugin != skills) {
                method = skills.getClass().getMethod(
                        "placeholderValue", UUID.class, String.class);
                skillsPlugin = skills;
                skillsMethod = method;
            }
            Object value = method.invoke(skills, uuid, params);
            return value == null ? null : String.valueOf(value);
        } catch (Exception e) {
            // Skills absent or without the method: placeholder stays raw.
            skillsMethod = null;
            skillsPlugin = null;
            return null;
        }
    }
}
