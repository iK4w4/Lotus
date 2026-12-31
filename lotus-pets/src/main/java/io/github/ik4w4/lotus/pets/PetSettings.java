package io.github.ik4w4.lotus.pets;

import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.EntityType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/** Validated config snapshot for LotusPets. */
public final class PetSettings {
    public static final class SoundSpec {
        public Sound sound; public float volume; public float pitch;
        SoundSpec(Sound sound, float volume, float pitch) {
            this.sound = sound; this.volume = volume; this.pitch = pitch;
        }
    }
    private final Logger logger;
    private final FileConfiguration c;
    public boolean shortAliases = true;
    public boolean petsEnabled = true;
    public List<String> worldBlacklist = new ArrayList<String>();
    public String title = "&d&l✦ PETS ✦";
    public Material fillerBorder = Material.BLACK_STAINED_GLASS_PANE;
    public Material fillerChecker = Material.GRAY_STAINED_GLASS_PANE;
    public Material fillerCorner = Material.PINK_STAINED_GLASS_PANE;
    public String fillerName = " ";
    public final Map<String, SoundSpec> sounds = new HashMap<String, SoundSpec>();
    public long clickCooldownMs = 300L;
    public long petRespawnCooldownSeconds = 60L;
    /** Cosmetic pets cannot die (default true; see PetService). */
    public boolean petInvulnerable = true;
    public boolean petFriendlyFire = false;
    public String petNameFormat = "&d{pet}";
    public boolean petNameVisible = true;
    public boolean noiseDefaultOn = false;
    public boolean followEnabled = true;
    public double followTeleportDistance = 14.0;
    public double followRight = 1.65;
    public double followForward = 1.65;
    public double followHover = 1.05;
    public double followSwimHover = 0.9;
    public double followBobAmplitude = 0.05;
    public long followBobPeriodTicks = 60L;
    public double followMaxSpeed = 0.42;
    public double followTurnSpeed = 10.0;
    public double followSettleRadius = 0.35;
    public double followAccel = 0.08;
    public double followFlyerSpeed = 0.50;
    public double followAnchorTurnSpeed = 6.0;
    public double followYFilter = 0.04;
    public long followSitAfterSeconds = 20L;
    public long interactCooldownMs = 1500L;
    public boolean particlesEnabled = true;
    public Particle particleType = Particle.HEART;
    public int particleCount = 3;
    public long particleIntervalTicks = 20L;

    public PetSettings(FileConfiguration config, Logger logger) {
        this.c = config; this.logger = logger; load();
    }
    public boolean worldBlocked(String world) {
        return PetValidate.worldBlocked(worldBlacklist, world);
    }
    public SoundSpec sound(String key) {
        SoundSpec s = sounds.get(key);
        return s == null ? sounds.get("click") : s;
    }
    private void load() {
        shortAliases = bool("commands.short-aliases", true);
        petsEnabled = bool("features.pets", true);
        worldBlacklist = PetValidate.sanitizeWorlds(
                c.getList("world-blacklists.pets"));
        title = str("gui.titles.pets", title);
        fillerBorder = material("gui.filler.border", fillerBorder);
        fillerChecker = material("gui.filler.checker", fillerChecker);
        fillerCorner = material("gui.filler.corner", fillerCorner);
        fillerName = str("gui.filler.name", fillerName);
        clickCooldownMs = clampLongKey("gui.click-cooldown-ms", 300L, 0L, 5000L);
        soundSpec("click", "UI_BUTTON_CLICK", 0.6f, 1.2f);
        soundSpec("pet", "ENTITY_EXPERIENCE_ORB_PICKUP", 0.7f, 1.4f);
        soundSpec("error", "ENTITY_VILLAGER_NO", 0.7f, 1.0f);
        petRespawnCooldownSeconds = clampLongKey(
                "pets.respawn-cooldown-seconds", 60L, 0L, 86400L);
        petInvulnerable = bool("pets.invulnerable", true);
        petFriendlyFire = bool("pets.friendly-fire", false);
        petNameFormat = str("pets.name.format",
                str("pets.name-format", petNameFormat));
        petNameVisible = bool("pets.name.visible", true);
        noiseDefaultOn = bool("pets.noise.default-on", false);
        followEnabled = bool("pets.follow.enabled", true);
        followTeleportDistance = clampDoubleKey(
                "pets.follow.teleport-distance", 14.0, 2.0, 128.0);
        followRight = clampDoubleKey(
                "pets.follow.right", 1.65, 0.0, 4.0);
        // Forward of the owner, never behind: the old
        // pets.follow.back key is dead (it hid the pet).
        followForward = clampDoubleKey(
                "pets.follow.forward", 1.65, -4.0, 4.0);
        followHover = clampDoubleKey(
                "pets.follow.hover", 1.05, 0.0, 4.0);
        followSwimHover = clampDoubleKey(
                "pets.follow.swim-hover", 0.9, 0.0, 4.0);
        followBobAmplitude = clampDoubleKey(
                "pets.follow.bob-amplitude", 0.05, 0.0, 0.5);
        followBobPeriodTicks = clampLongKey(
                "pets.follow.bob-period-ticks", 60L, 0L, 400L);
        followMaxSpeed = clampDoubleKey(
                "pets.follow.max-speed", 0.42, 0.1, 3.0);
        followTurnSpeed = clampDoubleKey(
                "pets.follow.turn-speed", 10.0, 1.0, 180.0);
        followSettleRadius = clampDoubleKey(
                "pets.follow.settle-radius", 0.35, 0.0, 2.0);
        followAccel = clampDoubleKey(
                "pets.follow.accel", 0.08, 0.01, 1.0);
        followFlyerSpeed = clampDoubleKey(
                "pets.follow.flyer-speed", 0.50, 0.1, 3.0);
        followAnchorTurnSpeed = clampDoubleKey(
                "pets.follow.anchor-turn-speed", 6.0, 0.5, 45.0);
        followYFilter = clampDoubleKey(
                "pets.follow.y-filter", 0.04, 0.001, 1.0);
        followSitAfterSeconds = clampLongKey(
                "pets.follow.sit-after-seconds", 20L, 0L, 3600L);
        interactCooldownMs = clampLongKey(
                "pets.interact-cooldown-ms", 1500L, 0L, 60000L);
        particlesEnabled = bool("pets.particles.enabled", true);
        particleCount = (int) clampLongKey(
                "pets.particles.count", 3L, 0L, 50L);
        particleIntervalTicks = clampLongKey(
                "pets.particles.interval-ticks", 20L, 1L, 200L);
        String particleName = str("pets.particles.type", "HEART");
        try {
            particleType = Particle.valueOf(
                    particleName.trim().toUpperCase(
                            java.util.Locale.ROOT));
            if (particleType.getDataType() != Void.class) {
                // Needs spawn data we do not supply; spawning it
                // would throw every particle tick.
                warn("pets.particles.type", particleName,
                        "HEART (that particle needs data)");
                particleType = Particle.HEART;
            }
        } catch (Exception e) {
            warn("pets.particles.type", particleName, "HEART");
            particleType = Particle.HEART;
        }
    }
    public void warn(String key, Object value, String fallback) {
        if (logger != null) logger.warning("config " + key + " = " + value
                + " is invalid, using " + fallback + ".");
    }
    private boolean bool(String key, boolean fallback) {
        if (!c.contains(key)) return fallback;
        if (!c.isBoolean(key)) { warn(key, c.get(key), "default " + fallback); return fallback; }
        return c.getBoolean(key, fallback);
    }
    private String str(String key, String fallback) {
        if (!c.contains(key)) return fallback;
        String v = c.getString(key);
        if (v == null) { warn(key, c.get(key), "default \"" + fallback + "\""); return fallback; }
        return v;
    }
    private long clampLongKey(String key, long fallback, long min, long max) {
        if (!c.contains(key)) return fallback;
        if (!c.isLong(key) && !c.isInt(key) && !c.isDouble(key)) {
            warn(key, c.get(key), "default " + fallback); return fallback;
        }
        long v = c.getLong(key, fallback);
        long clamped = PetValidate.clampLong(v, min, max);
        if (clamped != v) warn(key, Long.valueOf(v), "clamped to " + clamped);
        return clamped;
    }
    private double clampDoubleKey(String key, double fallback, double min, double max) {
        if (!c.contains(key)) return fallback;
        if (!c.isDouble(key) && !c.isInt(key) && !c.isLong(key)) {
            warn(key, c.get(key), "default " + fallback); return fallback;
        }
        double v = c.getDouble(key, fallback);
        double clamped = PetValidate.clampDouble(v, min, max);
        if (clamped != v) warn(key, Double.valueOf(v), "clamped to " + clamped);
        return clamped;
    }
    private Material material(String key, Material fallback) {
        if (!c.contains(key)) return fallback;
        String name = c.getString(key);
        Material m = PetCatalog.material(name);
        if (m == null || m == Material.AIR) {
            warn(key, name, "default " + fallback.name()); return fallback;
        }
        return m;
    }
    private void soundSpec(String key, String defSound, float defVol, float defPitch) {
        String base = "gui.sounds." + key;
        Sound sound = null;
        String name = c.contains(base + ".sound") ? c.getString(base + ".sound")
                : c.getString(base);
        if (name == null) name = defSound;
        if ("none".equalsIgnoreCase(name.trim())) {
            sounds.put(key, new SoundSpec(null, 0f, 1f));
            return;
        }
        try { sound = Sound.valueOf(name.trim().toUpperCase()); }
        catch (Exception e) {
            warn(base, name, "default sound " + defSound);
            try { sound = Sound.valueOf(defSound); }
            catch (Exception ignored) { sound = Sound.UI_BUTTON_CLICK; }
        }
        float volume = (float) clampDoubleKey(base + ".volume", defVol, 0.0, 2.0);
        float pitch = (float) clampDoubleKey(base + ".pitch", defPitch, 0.5, 2.0);
        sounds.put(key, new SoundSpec(sound, volume, pitch));
    }
    static boolean entityExists(String name) {
        if (name == null) return false;
        try { EntityType.valueOf(name.trim().toUpperCase()); return true; }
        catch (IllegalArgumentException e) { return false; }
    }
}
