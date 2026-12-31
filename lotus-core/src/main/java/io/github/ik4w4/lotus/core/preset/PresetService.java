package io.github.ik4w4.lotus.core.preset;

import io.github.ik4w4.lotus.core.LotusCorePlugin;
import io.github.ik4w4.lotus.core.api.ServerProfile;
import io.github.ik4w4.lotus.core.api.event.FeatureToggleEvent;
import io.github.ik4w4.lotus.core.api.event.PresetChangeEvent;
import io.github.ik4w4.lotus.core.config.ConfigBackup;
import io.github.ik4w4.lotus.core.config.ConfigEditor;
import io.github.ik4w4.lotus.core.config.YamlGuard;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Applies {@link ServerProfile}s and single feature toggles by
 * line-editing each installed module's config.yml (comments survive),
 * then reloading every Lotus module live. Absent modules are skipped
 * silently - Core+Skills alone is a valid install. Player data,
 * prices and XP tables are never touched.
 *
 * Writes are honest: a module/toggle is counted only after its
 * config file was actually written (backup + atomic rename), a
 * corrupt config.yml is backed up and left untouched instead of
 * being line-edited further, and every failure lands in
 * {@link Result#failedModules} / {@link Result#reloadFailedModules}
 * so callers report a partial apply instead of a false success.
 */
public final class PresetService {

    private final LotusCorePlugin plugin;

    public PresetService(LotusCorePlugin plugin) {
        this.plugin = plugin;
    }

    /** Outcome of an apply/toggle, for the command reply. */
    public static final class Result {
        public boolean cancelled;
        /** Modules whose config.yml was written successfully. */
        public int modulesWritten;
        /** Feature toggles in successfully written modules only. */
        public int togglesWritten;
        /** Feature toggles in modules whose write failed. */
        public int togglesFailed;
        public int togglesVetoed;
        /** Modules not installed/enabled (not a failure). */
        public final List<String> skippedModules = new ArrayList<String>();
        /** Installed modules whose config write failed. */
        public final List<String> failedModules = new ArrayList<String>();
        /** Modules written but whose live reload failed. */
        public final List<String> reloadFailedModules =
                new ArrayList<String>();

        /** True only when everything written also reloaded live. */
        public boolean ok() {
            return !cancelled && failedModules.isEmpty()
                    && reloadFailedModules.isEmpty();
        }

        /** Some modules applied, some failed: never report as ok. */
        public boolean partial() {
            return !cancelled && modulesWritten > 0 && !ok();
        }

        /** Count a module only after its write succeeded. */
        public void recordWritten(int toggles) {
            modulesWritten++;
            togglesWritten += toggles;
        }

        /** Count a failed module/toggles; never as written. */
        public void recordFailed(String module, int toggles) {
            if (!failedModules.contains(module)) {
                failedModules.add(module);
            }
            togglesFailed += toggles;
        }
    }

    public String currentProfile() {
        return plugin.coreConfig().profile;
    }

    /**
     * Apply a profile. Fires PresetChangeEvent first (cancellable),
     * then one FeatureToggleEvent per toggle. Custom only records
     * the label. Never returns null: a Core write failure aborts
     * before other modules are touched and is reported in the
     * result; a later module failure is a partial apply, counted
     * and named in the result.
     */
    public Result apply(ServerProfile profile) {
        Result result = new Result();
        PresetChangeEvent event = new PresetChangeEvent(
                currentProfile(), profile.id);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            result.cancelled = true;
            return result;
        }
        // Core first: profile label, setup done, difficulty.
        Map<String, String> coreWrites = new LinkedHashMap<String, String>();
        coreWrites.put("profile.current", profile.id);
        coreWrites.put("setup.completed", "true");
        if (profile.difficulty != null) {
            coreWrites.put("difficulty.preset", profile.difficulty);
        }
        int coreToggles = 0;
        Map<String, Boolean> coreFeatures = profile.features.get("LotusCore");
        if (coreFeatures != null) {
            coreToggles = addFeatureWrites("LotusCore", coreFeatures,
                    coreWrites, result);
        }
        if (!writeConfig(plugin, coreWrites)) {
            result.recordFailed("LotusCore", coreToggles);
            return result;
        }
        result.recordWritten(coreToggles);
        for (Map.Entry<String, Map<String, Boolean>> module
                : profile.features.entrySet()) {
            if (module.getKey().equals("LotusCore")) continue;
            Plugin target = Bukkit.getPluginManager().getPlugin(module.getKey());
            if (target == null || !target.isEnabled()) {
                result.skippedModules.add(module.getKey());
                continue;
            }
            Map<String, String> writes = new LinkedHashMap<String, String>();
            int toggles = addFeatureWrites(module.getKey(),
                    module.getValue(), writes, result);
            if (writes.isEmpty()) {
                continue;
            }
            if (writeConfig(target, writes)) {
                result.recordWritten(toggles);
            } else {
                result.recordFailed(module.getKey(), toggles);
            }
        }
        LotusCorePlugin.ReloadResult reload =
                plugin.reloadAllLotusChecked();
        if (!reload.coreReloaded) {
            result.reloadFailedModules.add("LotusCore");
        }
        result.reloadFailedModules.addAll(reload.failedModules);
        return result;
    }

    /** Queue non-vetoed toggles; returns how many were queued. */
    private int addFeatureWrites(String module, Map<String, Boolean> features,
                                 Map<String, String> writes, Result result) {
        int queued = 0;
        for (Map.Entry<String, Boolean> feature : features.entrySet()) {
            FeatureToggleEvent event = new FeatureToggleEvent(
                    module, feature.getKey(), feature.getValue().booleanValue());
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                result.togglesVetoed++;
                continue;
            }
            writes.put("features." + feature.getKey(),
                    feature.getValue().toString());
            queued++;
        }
        return queued;
    }

    /**
     * Single toggle: /lotus features <module> <feature> <on|off>.
     * Returns "ok" only when the toggle write, the profile-label
     * write and the live reload all succeeded; otherwise "vetoed",
     * "no-module", "write-failed", "label-failed" (toggle saved and
     * reloaded, profile label not) or "reload-failed" (saved, not
     * live yet).
     */
    public String setFeature(String pluginName, String feature, boolean on) {
        Plugin target = pluginName.equals("LotusCore") ? plugin
                : Bukkit.getPluginManager().getPlugin(pluginName);
        if (target == null || !target.isEnabled()) return "no-module";
        FeatureToggleEvent event = new FeatureToggleEvent(pluginName, feature, on);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) return "vetoed";
        Map<String, String> writes = new LinkedHashMap<String, String>();
        writes.put("features." + feature, Boolean.toString(on));
        // Hand-tuning a toggle means the server is custom now.
        boolean labelOk;
        if (target == plugin) {
            writes.put("profile.current", "custom");
            if (!writeConfig(target, writes)) return "write-failed";
            labelOk = true;
        } else {
            if (!writeConfig(target, writes)) return "write-failed";
            Map<String, String> label =
                    new LinkedHashMap<String, String>();
            label.put("profile.current", "custom");
            labelOk = writeConfig(plugin, label);
        }
        LotusCorePlugin.ReloadResult reload =
                plugin.reloadAllLotusChecked();
        if (!reload.ok()) return "reload-failed";
        return labelOk ? "ok" : "label-failed";
    }

    /** Current features.* values of an installed module, file order. */
    public Map<String, Boolean> featuresOf(String pluginName) {
        Map<String, Boolean> out = new LinkedHashMap<String, Boolean>();
        Plugin target = pluginName.equals("LotusCore") ? plugin
                : Bukkit.getPluginManager().getPlugin(pluginName);
        if (target == null) return out;
        List<String> lines = readLines(new File(
                target.getDataFolder(), "config.yml"));
        if (lines == null) return out;
        for (String path : ConfigEditor.scalarPaths(lines)) {
            if (path.startsWith("features.")) {
                Boolean value = ConfigEditor.boolValue(
                        ConfigEditor.get(lines, path));
                out.put(path.substring("features.".length()),
                        Boolean.valueOf(Boolean.TRUE.equals(value)));
            }
        }
        return out;
    }

    /**
     * Line-edit one module's config.yml: corrupt YAML is backed up
     * and refused, the edited result must still parse, and the
     * write itself is backup + atomic rename (comments survive).
     */
    private boolean writeConfig(Plugin target, Map<String, String> writes) {
        File file = new File(target.getDataFolder(), "config.yml");
        if (YamlGuard.backupIfCorrupt(file, plugin.getLogger()) != null) {
            plugin.getLogger().warning("preset: " + target.getName()
                    + " config.yml is corrupt; not writing it.");
            return false;
        }
        List<String> lines = readLines(file);
        if (lines == null) return false;
        for (Map.Entry<String, String> write : writes.entrySet()) {
            if (!ConfigEditor.set(lines, write.getKey(), write.getValue())) {
                plugin.getLogger().warning("preset: could not set "
                        + write.getKey() + " in " + target.getName()
                        + " config.yml (section?)");
                return false;
            }
        }
        try {
            YamlGuard.loadStrict(joinLines(lines));
        } catch (Exception e) {
            plugin.getLogger().warning("preset: edited " + target.getName()
                    + " config.yml would not parse (" + YamlGuard.describe(e)
                    + "); not writing it.");
            return false;
        }
        try {
            ConfigBackup.writeLinesAtomically(file, lines,
                    plugin.getLogger());
            return true;
        } catch (Exception e) {
            plugin.getLogger().warning("preset: save failed for "
                    + target.getName() + ": " + e.getMessage());
            return false;
        }
    }

    private static String joinLines(List<String> lines) {
        StringBuilder out = new StringBuilder();
        for (String line : lines) out.append(line).append('\n');
        return out.toString();
    }

    static List<String> readLines(File file) {
        try {
            return new ArrayList<String>(Files.readAllLines(
                    file.toPath(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }
}
