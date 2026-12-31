package io.github.ik4w4.lotus.world;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lobby setup engine behind /lotus lobby setup (wizard GUI) and the
 * /lotus lobby admin subcommands: template generation, config-backed
 * spawn/NPC positions, hologram, particles, region backup/undo and
 * JSON schematic export/import.
 *
 * Safety shape for every destructive op (generate/import/undo):
 * validate everything first, snapshot the exact region (air included)
 * to lobby-backups/, only then place blocks. Undo restores the newest
 * snapshot and snapshots the replaced region first, so undoing again
 * redoes. Nothing here runs on enable except hologram/position sync:
 * generation only ever happens on an explicit admin command/click.
 */
public final class LobbyManager {
    private final LotusWorldPlugin plugin;
    private final List<ArmorStand> hologramStands =
            new ArrayList<ArmorStand>();
    private Particle cachedParticle;
    private String cachedParticleName = "";
    private boolean particleWarned;

    public LobbyManager(LotusWorldPlugin plugin) { this.plugin = plugin; }

    /** One config.yml edit (scalar or string list) in a batch. */
    public static final class Edit {
        final String[] path;
        final String value;
        final List<String> list;
        private Edit(String[] path, String value, List<String> list) {
            this.path = path; this.value = value; this.list = list;
        }
        public static Edit scalar(String value, String... path) {
            return new Edit(path, value, null);
        }
        public static Edit quoted(String value, String... path) {
            return new Edit(path, LobbyConfigWriter.quote(value), null);
        }
        public static Edit bool(boolean value, String... path) {
            return new Edit(path, String.valueOf(value), null);
        }
        public static Edit number(long value, String... path) {
            return new Edit(path, String.valueOf(value), null);
        }
        public static Edit decimal(double value, String... path) {
            return new Edit(path, String.valueOf(value), null);
        }
        public static Edit stringList(List<String> values, String... path) {
            return new Edit(path, null, values);
        }
    }

    /**
     * Apply config edits comment-preservingly, then live-reload.
     * Returns false (and messages the sender) when the file cannot be
     * written; in that case nothing changes.
     */
    public boolean applyEdits(CommandSender sender, List<Edit> edits) {
        File file = new File(plugin.getDataFolder(), "config.yml");
        try {
            String yaml = new String(Files.readAllBytes(file.toPath()),
                    StandardCharsets.UTF_8);
            for (Edit edit : edits) {
                yaml = edit.list != null
                        ? LobbyConfigWriter.setStringList(
                                yaml, edit.path, edit.list)
                        : LobbyConfigWriter.setScalar(
                                yaml, edit.path, edit.value);
            }
            File tmp = new File(plugin.getDataFolder(), "config.yml.tmp");
            Files.write(tmp.toPath(), yaml.getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(tmp.toPath(), file.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (Exception atomicFailed) {
                Files.move(tmp.toPath(), file.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("LotusWorld config write failed: "
                    + e.getMessage());
            if (sender != null) {
                plugin.sendMessage(sender, "lobby.config-write-failed",
                        "reason", String.valueOf(e.getMessage()));
            }
            return false;
        }
        plugin.reloadLotus();
        return true;
    }

    public boolean applyEdit(CommandSender sender, Edit edit) {
        return applyEdits(sender, Collections.singletonList(edit));
    }

    // ---- spawn / NPC positions (config authoritative, DB synced) ----

    /** Called on enable/reload before NPC/hologram spawn. No config writes. */
    void syncFromConfig() {
        WorldConfig cfg = plugin.cfg;
        if (!cfg.lobbySpawnConfig.isEmpty()
                && !cfg.lobbySpawnConfig.equals(plugin.store.meta("lobby"))) {
            plugin.store.setMeta("lobby", cfg.lobbySpawnConfig);
        }
        for (Map.Entry<String, String> e : cfg.lobbyNpcPositions.entrySet()) {
            String type = e.getKey();
            if (!cfg.npcTypes.contains(type)) {
                plugin.getLogger().warning("LotusWorld config: "
                        + "lobby.npc-positions." + type
                        + " is not a known NPC type, skipped.");
                continue;
            }
            WorldStore.Loc loc = WorldStore.Loc.decode(e.getValue());
            if (loc == null) continue;
            WorldStore.Npc existing = firstNpcOfType(type);
            if (existing == null) {
                plugin.store.addNpc(type, loc);
            } else if (!loc.encode().equals(existing.loc.encode())) {
                plugin.store.updateNpc(existing.id, loc);
            }
        }
    }

    WorldStore.Npc firstNpcOfType(String type) {
        for (WorldStore.Npc npc : plugin.store.npcs) {
            if (npc.type.equals(type)) return npc;
        }
        return null;
    }

    /** Set lobby spawn here: database point + config lobby.spawn. */
    public boolean setSpawn(Player p, Location loc) {
        String encoded = LotusWorldPlugin.fromLocation(loc).encode();
        plugin.store.setMeta("lobby", encoded);
        boolean written = applyEdit(p,
                Edit.quoted(encoded, "lobby", "spawn"));
        if (!written) refreshHologram(); // DB point still moved
        return written;
    }

    /** Set one NPC type's position here (existing armor-stand system). */
    public boolean setNpcPosition(Player p, String type, Location loc) {
        String encoded = LotusWorldPlugin.fromLocation(loc).encode();
        WorldStore.Npc existing = firstNpcOfType(type);
        if (existing == null) {
            plugin.store.addNpc(type, LotusWorldPlugin.fromLocation(loc));
        } else {
            plugin.store.updateNpc(existing.id,
                    LotusWorldPlugin.fromLocation(loc));
        }
        // Reload respawns NPCs from the DB at the new spot.
        return applyEdit(p, Edit.quoted(encoded,
                "lobby", "npc-positions", type));
    }

    public boolean clearNpcPosition(Player p, String type) {
        // Remove the wizard-managed NPC from the DB too: clearing
        // only the config value left the armor stand respawning on
        // every reload (sync skips empty positions, DB row stayed).
        WorldStore.Npc existing = firstNpcOfType(type);
        if (existing != null) plugin.store.removeNpc(existing.id);
        return applyEdit(p, Edit.quoted("",
                "lobby", "npc-positions", type));
    }

    /** NPC types in ring order: shipped six first, custom alphabetical. */
    List<String> ringTypes() {
        List<String> order = new ArrayList<String>(Arrays.asList(
                "shop", "quests", "level", "daily", "survival", "menu"));
        List<String> types = new ArrayList<String>();
        for (String type : order) {
            if (plugin.cfg.npcTypes.contains(type)) types.add(type);
        }
        List<String> custom = new ArrayList<String>(plugin.cfg.npcTypes);
        custom.removeAll(order);
        Collections.sort(custom);
        types.addAll(custom);
        return types;
    }

    /** Arrange one NPC per type in a ring around the spawn, facing it. */
    public boolean npcRing(Player p) {
        Location spawn = plugin.lobbyLocation();
        if (spawn == null) {
            plugin.sendMessage(p, "lobby.npc-ring-no-spawn");
            return false;
        }
        List<String> types = ringTypes();
        List<Edit> edits = new ArrayList<Edit>();
        for (int i = 0; i < types.size(); i++) {
            double[] slot = LobbyTemplate.ringSlot(i, types.size(),
                    plugin.cfg.npcRingRadius);
            Location loc = new Location(spawn.getWorld(),
                    spawn.getX() + slot[0], spawn.getY(),
                    spawn.getZ() + slot[1], (float) slot[2], 0f);
            String type = types.get(i);
            WorldStore.Npc existing = firstNpcOfType(type);
            if (existing == null) {
                plugin.store.addNpc(type,
                        LotusWorldPlugin.fromLocation(loc));
            } else {
                plugin.store.updateNpc(existing.id,
                        LotusWorldPlugin.fromLocation(loc));
            }
            edits.add(Edit.quoted(
                    LotusWorldPlugin.fromLocation(loc).encode(),
                    "lobby", "npc-positions", type));
        }
        if (!applyEdits(p, edits)) return false;
        plugin.sendMessage(p, "lobby.npc-ring-done",
                "count", String.valueOf(types.size()));
        return true;
    }

    // ---- settings (wizard + commands share these) ----

    public boolean protectionValue(String key) {
        WorldConfig cfg = plugin.cfg;
        if (key.equals("break")) return cfg.protBreak;
        if (key.equals("place")) return cfg.protPlace;
        if (key.equals("interact")) return cfg.protInteract;
        if (key.equals("bucket")) return cfg.protBucket;
        if (key.equals("pvp")) return cfg.protPvp;
        if (key.equals("mob-damage")) return cfg.protMobDamage;
        if (key.equals("damage")) {
            return cfg.protMobDamage && cfg.protFall && cfg.protEnvironment;
        }
        if (key.equals("hunger")) return cfg.protHunger;
        if (key.equals("fall-damage")) return cfg.protFall;
        if (key.equals("environment-damage")) return cfg.protEnvironment;
        if (key.equals("explosions")) return cfg.protExplosions;
        if (key.equals("pistons")) return cfg.protPistons;
        if (key.equals("fluid")) return cfg.protFluid;
        if (key.equals("fire")) return cfg.protFire;
        if (key.equals("mob-spawn")) return cfg.protMobSpawn;
        if (key.equals("item-drop")) return cfg.protItemDrop;
        if (key.equals("item-pickup")) return cfg.protItemPickup;
        return false;
    }

    public boolean setProtection(CommandSender sender, String key,
                                 boolean value) {
        List<Edit> edits = new ArrayList<Edit>();
        if (key.equals("damage")) {
            for (String groupKey : LobbyTemplate.DAMAGE_GROUP) {
                edits.add(Edit.bool(value,
                        "lobby", "protection", groupKey));
            }
        } else {
            edits.add(Edit.bool(value, "lobby", "protection", key));
        }
        return applyEdits(sender, edits);
    }

    /** Pick a material for one role: copies the current palette into
     *  custom first, so other roles keep their current look. */
    public boolean setMaterial(CommandSender sender, String role,
                               String materialName) {
        List<Edit> edits = new ArrayList<Edit>();
        for (String r : LobbyTemplate.ROLES) {
            String value = r.equals(role) ? materialName
                    : plugin.cfg.templateMaterials.get(r);
            edits.add(Edit.quoted(value,
                    "lobby", "template", "palettes", "custom", r));
        }
        edits.add(Edit.quoted("custom", "lobby", "template", "palette"));
        return applyEdits(sender, edits);
    }

    // ---- hologram (invisible armor stands, one per line) ----

    void refreshHologram() {
        despawnHologram();
        WorldConfig cfg = plugin.cfg;
        if (!cfg.fLobby || !cfg.hologramEnabled) return;
        Location lobby = plugin.lobbyLocation();
        if (lobby == null) return;
        double anchorY = lobby.getY() + cfg.hologramOffsetY;
        removeStaleHologramStands(lobby, anchorY);
        for (int i = 0; i < cfg.hologramLines.size(); i++) {
            String line = cfg.hologramLines.get(i);
            if (line == null || line.trim().isEmpty()) continue;
            Location loc = new Location(lobby.getWorld(), lobby.getX(),
                    LobbyTemplate.hologramLineY(anchorY, i,
                            cfg.hologramSpacing),
                    lobby.getZ(), lobby.getYaw(), 0f);
            Entity e = lobby.getWorld().spawnEntity(loc,
                    EntityType.ARMOR_STAND);
            if (!(e instanceof ArmorStand)) { e.remove(); continue; }
            ArmorStand stand = (ArmorStand) e;
            stand.setVisible(false);
            stand.setMarker(true);
            stand.setSmall(true);
            stand.setGravity(false);
            stand.setInvulnerable(true);
            stand.setCollidable(false);
            stand.setRemoveWhenFarAway(false);
            stand.setPersistent(false);
            stand.setCustomName(WorldMath.colorize(line));
            stand.setCustomNameVisible(true);
            stand.addScoreboardTag("lotus_hologram");
            hologramStands.add(stand);
        }
    }

    void despawnHologram() {
        for (ArmorStand stand : hologramStands) {
            if (stand != null && stand.isValid()) stand.remove();
        }
        hologramStands.clear();
    }

    boolean isHologram(Entity entity) {
        return entity != null
                && entity.getScoreboardTags().contains("lotus_hologram");
    }

    private void removeStaleHologramStands(Location lobby, double anchorY) {
        Location anchor = new Location(lobby.getWorld(), lobby.getX(),
                anchorY, lobby.getZ());
        for (Entity e : lobby.getWorld().getNearbyEntities(anchor, 3, 6, 3)) {
            if (e instanceof ArmorStand && isHologram(e)
                    && !hologramStands.contains(e)) {
                e.remove();
            }
        }
    }

    // ---- particles ----

    void particleTick() {
        WorldConfig cfg = plugin.cfg;
        if (!cfg.fLobby || !cfg.particlesEnabled) return;
        Location lobby = plugin.lobbyLocation();
        if (lobby == null) return;
        boolean nearby = false;
        for (Player p : lobby.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(lobby) <= 64 * 64) {
                nearby = true;
                break;
            }
        }
        if (!nearby) return;
        Particle particle = resolveParticle(cfg.particlesType);
        if (particle == null) return;
        for (int i = 0; i < cfg.particlesCount; i++) {
            double theta = 2 * Math.PI * i / cfg.particlesCount;
            Location loc = new Location(lobby.getWorld(),
                    lobby.getX() + cfg.particlesRadius * Math.sin(theta),
                    lobby.getY() + 1.0,
                    lobby.getZ() - cfg.particlesRadius * Math.cos(theta));
            try {
                lobby.getWorld().spawnParticle(particle, loc, 1,
                        0, 0, 0, cfg.particlesSpeed);
            } catch (Exception e) {
                // e.g. a particle type that needs extra data (DUST):
                // warn once and stop, never spam the task log.
                if (!particleWarned) {
                    particleWarned = true;
                    plugin.getLogger().warning("LotusWorld config: particle '"
                            + cfg.particlesType + "' cannot spawn without "
                            + "extra data (" + e.getMessage()
                            + "), particles off.");
                }
                cachedParticle = null;
                return;
            }
        }
    }

    /** Particle lookup compiling on both tiers (enum vs registry). */
    private Particle resolveParticle(String name) {
        if (name.equals(cachedParticleName)) return cachedParticle;
        cachedParticleName = name;
        cachedParticle = null;
        try {
            Method valueOf = Particle.class.getMethod("valueOf", String.class);
            Object v = valueOf.invoke(null, name);
            if (v instanceof Particle) cachedParticle = (Particle) v;
        } catch (Exception ignored) { }
        if (cachedParticle == null) {
            try {
                Field field = Particle.class.getField(name);
                Object v = field.get(null);
                if (v instanceof Particle) cachedParticle = (Particle) v;
            } catch (Exception ignored) { }
        }
        if (cachedParticle == null && !particleWarned) {
            particleWarned = true;
            plugin.getLogger().warning("LotusWorld config: unknown particle '"
                    + name + "' for lobby.particles.type, particles off.");
        }
        return cachedParticle;
    }

    // ---- region snapshot / restore ----

    File backupDir() {
        return new File(plugin.getDataFolder(), "lobby-backups");
    }

    File schematicDir() {
        return new File(plugin.getDataFolder(), "schematics");
    }

    List<String> backupNames() {
        return jsonNames(backupDir());
    }

    List<String> schematicNames() {
        return jsonNames(schematicDir());
    }

    private List<String> jsonNames(File dir) {
        List<String> names = new ArrayList<String>();
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                String name = f.getName();
                if (name.endsWith(".json")) {
                    names.add(name.substring(0, name.length() - 5));
                }
            }
        }
        Collections.sort(names);
        return names;
    }

    String latestBackupName() {
        File[] files = backupDir().listFiles();
        if (files == null) return null;
        File newest = null;
        for (File f : files) {
            if (!f.getName().endsWith(".json")) continue;
            if (newest == null
                    || f.lastModified() > newest.lastModified()
                    || (f.lastModified() == newest.lastModified()
                            && f.getName().compareTo(newest.getName()) > 0)) {
                newest = f;
            }
        }
        return newest == null ? null
                : newest.getName().substring(
                        0, newest.getName().length() - 5);
    }

    private String newBackupName() {
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS",
                Locale.ROOT).format(new Date());
        String base = "backup-" + stamp;
        String name = base;
        int suffix = 2;
        while (new File(backupDir(), name + ".json").exists()) {
            name = base + "-" + suffix++;
        }
        return name;
    }

    /**
     * Snapshot a box (min corner + size) to a JSON file. Origin offset
     * is the spawn block inside the box. Returns blocks written.
     */
    private int snapshot(World world, int minX, int minY, int minZ,
                         int sizeX, int sizeY, int sizeZ,
                         int originX, int originY, int originZ,
                         boolean includeAir, String name, File file)
            throws Exception {
        LobbySchematic.Schematic schematic = new LobbySchematic.Schematic();
        schematic.name = name;
        schematic.world = world.getName();
        schematic.sizeX = sizeX; schematic.sizeY = sizeY;
        schematic.sizeZ = sizeZ;
        schematic.originX = originX; schematic.originY = originY;
        schematic.originZ = originZ;
        schematic.minX = minX; schematic.minY = minY; schematic.minZ = minZ;
        schematic.hasMin = true;
        schematic.includeAir = includeAir;
        for (int y = 0; y < sizeY; y++) {
            for (int x = 0; x < sizeX; x++) {
                for (int z = 0; z < sizeZ; z++) {
                    Block block = world.getBlockAt(
                            minX + x, minY + y, minZ + z);
                    Material type = block.getType();
                    boolean air = type == Material.AIR
                            || type.name().equals("CAVE_AIR")
                            || type.name().equals("VOID_AIR");
                    if (air && !includeAir) continue;
                    schematic.blocks.add(new LobbySchematic.BlockEntry(
                            x, y, z, type.name(),
                            block.getBlockData().getAsString()));
                }
            }
        }
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        Files.write(file.toPath(), LobbySchematic.toJson(schematic)
                .getBytes(StandardCharsets.UTF_8));
        return schematic.blocks.size();
    }

    private void pruneBackups() {
        int max = plugin.cfg.backupMaxBackups;
        if (max <= 0) return;
        File[] files = backupDir().listFiles();
        if (files == null) return;
        List<File> auto = new ArrayList<File>();
        for (File f : files) {
            if (f.getName().startsWith("backup-")
                    && f.getName().endsWith(".json")) auto.add(f);
        }
        Collections.sort(auto, new Comparator<File>() {
            public int compare(File a, File b) {
                int byTime = Long.compare(a.lastModified(), b.lastModified());
                return byTime != 0 ? byTime
                        : a.getName().compareTo(b.getName());
            }
        });
        while (auto.size() > max) {
            File oldest = auto.remove(0);
            if (!oldest.delete()) {
                plugin.getLogger().warning("LotusWorld: could not prune "
                        + "old lobby backup " + oldest.getName());
                break;
            }
        }
    }

    /** Snapshot the template region around a centre block as a backup. */
    private String backupRegion(World world, int centerX, int centerY,
                                int centerZ, int[] bounds) throws Exception {
        String name = newBackupName();
        snapshot(world,
                centerX + bounds[0], centerY + bounds[1],
                centerZ + bounds[2],
                bounds[3] - bounds[0] + 1, bounds[4] - bounds[1] + 1,
                bounds[5] - bounds[2] + 1,
                -bounds[0], -bounds[1], -bounds[2],
                true, name, new File(backupDir(), name + ".json"));
        pruneBackups();
        return name;
    }

    private int worldMinY(World world) {
        try {
            Method m = world.getClass().getMethod("getMinHeight");
            Object v = m.invoke(world);
            if (v instanceof Number) return ((Number) v).intValue();
        } catch (Exception ignored) { }
        return 0;
    }

    private int worldMaxY(World world) {
        // getMaxHeight is exclusive (256 on classic) on both tiers.
        try {
            return world.getMaxHeight();
        } catch (Exception e) {
            return 256;
        }
    }

    /** Largest legitimate region volume from config caps: a crafted
     *  schematic/backup bigger than this is refused before the
     *  destination snapshot loop ever runs. */
    private long maxRegionVolume() {
        long side = 2L * plugin.cfg.templateMaxSize + 1;
        return Math.max(side * side * plugin.cfg.templateMaxDepth,
                Math.max(plugin.cfg.schematicMaxBlocks,
                        plugin.cfg.templateMaxBlocks));
    }

    private boolean fitsHeight(World world, int minY, int maxY) {
        return minY >= worldMinY(world) && maxY < worldMaxY(world);
    }

    // ---- generate ----

    /**
     * Generate a template at the admin's feet and make it the lobby.
     * Args already validated/persisted by the caller where given;
     * template/size/depth/palette here are the effective values.
     */
    public boolean generate(Player p, String template, int size, int depth) {
        WorldConfig cfg = plugin.cfg;
        int count = LobbyTemplate.count(template, size, depth);
        if (count > cfg.templateMaxBlocks) {
            plugin.sendMessage(p, "lobby.too-many-blocks",
                    "blocks", String.format(Locale.US, "%,d", count),
                    "max", String.valueOf(cfg.templateMaxBlocks));
            return false;
        }
        // Resolve every role material before touching the world.
        Map<String, Material> materials = new HashMap<String, Material>();
        for (String role : LobbyTemplate.ROLES) {
            Material mat = Material.matchMaterial(
                    cfg.templateMaterials.get(role));
            if (mat == null || !mat.isBlock()) {
                plugin.sendMessage(p, "lobby.generate-failed", "reason",
                        "material for role " + role + " is not a block");
                return false;
            }
            materials.put(role, mat);
        }
        Location feet = p.getLocation();
        int cx = feet.getBlockX(), cy = feet.getBlockY(),
                cz = feet.getBlockZ();
        World world = p.getWorld();
        int[] bounds = LobbyTemplate.bounds(template, size, depth);
        if (!template.equals(LobbyTemplate.NONE)
                && !fitsHeight(world, cy + bounds[1], cy + bounds[4])) {
            plugin.sendMessage(p, "lobby.height-blocked");
            return false;
        }
        String backup = "-";
        try {
            if (!template.equals(LobbyTemplate.NONE)) {
                backup = backupRegion(world, cx, cy, cz, bounds);
            }
            for (LobbyTemplate.Block block
                    : LobbyTemplate.blocks(template, size, depth)) {
                world.getBlockAt(cx + block.dx, cy + block.dy,
                        cz + block.dz)
                        .setType(materials.get(block.role), false);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("LotusWorld lobby generate failed: "
                    + e.getMessage());
            plugin.sendMessage(p, "lobby.generate-failed",
                    "reason", String.valueOf(e.getMessage()));
            return false;
        }
        Location spawn = new Location(world, cx + 0.5, cy, cz + 0.5,
                feet.getYaw(), 0f);
        setSpawn(p, spawn);
        p.teleport(spawn);
        plugin.playSound(p, "lobby");
        if (template.equals(LobbyTemplate.NONE)) {
            plugin.sendMessage(p, "lobby.generated-none");
        } else {
            plugin.sendMessage(p, "lobby.generated",
                    "template", template, "size", String.valueOf(size),
                    "blocks", String.format(Locale.US, "%,d", count), "backup", backup);
            if (size > plugin.cfg.lobbyRadius) {
                plugin.sendMessage(p, "lobby.radius-hint",
                        "size", String.valueOf(size),
                        "radius", String.valueOf(
                                (int) plugin.cfg.lobbyRadius));
            }
        }
        return true;
    }

    // ---- backup / undo / export / import ----

    public boolean backupNow(Player p, String name) {
        Location center = plugin.lobbyLocation();
        if (center == null) center = p.getLocation();
        WorldConfig cfg = plugin.cfg;
        int[] bounds = LobbyTemplate.bounds(cfg.templateType,
                cfg.templateSize, cfg.templateDepth);
        int cx = center.getBlockX(), cy = center.getBlockY(),
                cz = center.getBlockZ();
        if (!fitsHeight(center.getWorld(), cy + bounds[1], cy + bounds[4])) {
            plugin.sendMessage(p, "lobby.height-blocked");
            return false;
        }
        try {
            String backupName = name == null ? newBackupName() : name;
            File file = new File(backupDir(), backupName + ".json");
            if (name != null && file.exists()) {
                // Named backups are restore points: never silently
                // overwrite one (export already refuses the same).
                plugin.sendMessage(p, "lobby.backup-failed", "reason",
                        "lobby-backups/" + backupName
                                + ".json already exists");
                return false;
            }
            int blocks = snapshot(center.getWorld(),
                    cx + bounds[0], cy + bounds[1], cz + bounds[2],
                    bounds[3] - bounds[0] + 1, bounds[4] - bounds[1] + 1,
                    bounds[5] - bounds[2] + 1,
                    -bounds[0], -bounds[1], -bounds[2],
                    true, backupName, file);
            pruneBackups();
            plugin.sendMessage(p, "lobby.backup-created",
                    "name", backupName, "blocks", String.format(Locale.US, "%,d", blocks));
            return true;
        } catch (Exception e) {
            plugin.sendMessage(p, "lobby.backup-failed",
                    "reason", String.valueOf(e.getMessage()));
            return false;
        }
    }

    /**
     * Restore a schematic into a world at an absolute min corner.
     * Pre-resolves all block data, snapshots the destination first,
     * then places. Returns {blocksPlaced, backupName} or null after
     * messaging the failure.
     */
    private String[] restore(Player p, LobbySchematic.Schematic schematic,
                             World world, int minX, int minY, int minZ) {
        if (schematic.volume() > maxRegionVolume()) {
            plugin.sendMessage(p, "lobby.too-many-blocks",
                    "blocks", String.format(Locale.US, "%,d", schematic.volume()),
                    "max", String.valueOf(maxRegionVolume()));
            return null;
        }
        if (!fitsHeight(world, minY, minY + schematic.sizeY - 1)) {
            plugin.sendMessage(p, "lobby.height-blocked");
            return null;
        }
        List<LobbySchematic.BlockEntry> entries =
                new ArrayList<LobbySchematic.BlockEntry>(schematic.blocks);
        Collections.sort(entries,
                new Comparator<LobbySchematic.BlockEntry>() {
            public int compare(LobbySchematic.BlockEntry a,
                               LobbySchematic.BlockEntry b) {
                return Integer.compare(a.y, b.y);
            }
        });
        List<BlockData> resolved = new ArrayList<BlockData>(entries.size());
        for (LobbySchematic.BlockEntry entry : entries) {
            BlockData data = null;
            if (entry.data != null && !entry.data.isEmpty()) {
                try {
                    data = Bukkit.createBlockData(entry.data);
                } catch (Exception ignored) { }
            }
            if (data == null) {
                Material mat = Material.matchMaterial(entry.material);
                if (mat == null) {
                    plugin.sendMessage(p, "lobby.schematic-failed",
                            "reason", "unknown material " + entry.material
                                    + " on this server version");
                    return null;
                }
                data = mat.createBlockData();
            }
            resolved.add(data);
        }
        String backup;
        try {
            int[] bounds = {0, 0, 0, schematic.sizeX - 1,
                    schematic.sizeY - 1, schematic.sizeZ - 1};
            backup = backupRegion(world, minX, minY, minZ, bounds);
            for (int i = 0; i < entries.size(); i++) {
                LobbySchematic.BlockEntry entry = entries.get(i);
                world.getBlockAt(minX + entry.x, minY + entry.y,
                        minZ + entry.z)
                        .setBlockData(resolved.get(i), false);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("LotusWorld lobby restore failed: "
                    + e.getMessage());
            plugin.sendMessage(p, "lobby.schematic-failed",
                    "reason", String.valueOf(e.getMessage()));
            return null;
        }
        return new String[]{String.valueOf(entries.size()), backup};
    }

    private LobbySchematic.Schematic readSchematic(Player p, File file) {
        try {
            String json = new String(Files.readAllBytes(file.toPath()),
                    StandardCharsets.UTF_8);
            long cap = maxRegionVolume();
            // Canonical JSON v1; legacy mod .txt still reads.
            return LobbySchematic.fromAny(json,
                    (int) Math.min(Integer.MAX_VALUE, cap));
        } catch (Exception e) {
            plugin.sendMessage(p, "lobby.schematic-failed",
                    "reason", String.valueOf(e.getMessage()));
            return null;
        }
    }

    public boolean undo(Player p, String name) {
        String backupName = name == null ? latestBackupName() : name;
        if (backupName == null) {
            plugin.sendMessage(p, "lobby.undo-none");
            return false;
        }
        File file = new File(backupDir(), backupName + ".json");
        if (!file.exists()) {
            plugin.sendMessage(p, "lobby.undo-missing", "name", backupName);
            return false;
        }
        LobbySchematic.Schematic schematic = readSchematic(p, file);
        if (schematic == null) return false;
        World world = schematic.world.isEmpty() ? p.getWorld()
                : Bukkit.getWorld(schematic.world);
        if (world == null) {
            plugin.sendMessage(p, "lobby.schematic-failed", "reason",
                    "world " + schematic.world + " is not loaded");
            return false;
        }
        int minX, minY, minZ;
        if (schematic.hasMin) {
            minX = schematic.minX; minY = schematic.minY;
            minZ = schematic.minZ;
        } else {
            Location center = plugin.lobbyLocation();
            if (center == null) center = p.getLocation();
            minX = center.getBlockX() - schematic.originX;
            minY = center.getBlockY() - schematic.originY;
            minZ = center.getBlockZ() - schematic.originZ;
        }
        String[] result = restore(p, schematic, world, minX, minY, minZ);
        if (result == null) return false;
        plugin.playSound(p, "lobby-setup");
        plugin.sendMessage(p, "lobby.undo-done", "name", backupName,
                "blocks", result[0], "backup", result[1]);
        return true;
    }

    public boolean exportSchematic(Player p, String name, int size) {
        File file = new File(schematicDir(), name + ".json");
        if (file.exists()) {
            plugin.sendMessage(p, "lobby.schematic-failed", "reason",
                    "schematics/" + name + ".json already exists");
            return false;
        }
        Location center = plugin.lobbyLocation();
        if (center == null) center = p.getLocation();
        int depth = plugin.cfg.templateDepth;
        int[] bounds = LobbyTemplate.bounds(LobbyTemplate.FLAT, size, depth);
        int cx = center.getBlockX(), cy = center.getBlockY(),
                cz = center.getBlockZ();
        if (!fitsHeight(center.getWorld(), cy + bounds[1], cy + bounds[4])) {
            plugin.sendMessage(p, "lobby.height-blocked");
            return false;
        }
        if (LobbyTemplate.volume(bounds) > plugin.cfg.schematicMaxBlocks) {
            plugin.sendMessage(p, "lobby.too-many-blocks",
                    "blocks", String.format(Locale.US, "%,d", LobbyTemplate.volume(bounds)),
                    "max", String.valueOf(plugin.cfg.schematicMaxBlocks));
            return false;
        }
        try {
            int blocks = snapshot(center.getWorld(),
                    cx + bounds[0], cy + bounds[1], cz + bounds[2],
                    bounds[3] - bounds[0] + 1, bounds[4] - bounds[1] + 1,
                    bounds[5] - bounds[2] + 1,
                    -bounds[0], -bounds[1], -bounds[2],
                    false, name, file);
            plugin.sendMessage(p, "lobby.export-done", "name", name,
                    "blocks", String.format(Locale.US, "%,d", blocks));
            return true;
        } catch (Exception e) {
            plugin.sendMessage(p, "lobby.schematic-failed",
                    "reason", String.valueOf(e.getMessage()));
            return false;
        }
    }

    /** Import aligning the schematic origin with lobby spawn or here. */
    public boolean importSchematic(Player p, String name, boolean here) {
        File file = new File(schematicDir(), name + ".json");
        if (!file.exists()) {
            // Legacy mod export (.txt) still imports.
            File legacy = new File(schematicDir(), name + ".txt");
            if (legacy.exists()) file = legacy;
        }
        if (!file.exists()) {
            plugin.sendMessage(p, "lobby.schematic-failed", "reason",
                    "no schematics/" + name + ".json");
            return false;
        }
        LobbySchematic.Schematic schematic = readSchematic(p, file);
        if (schematic == null) return false;
        if (schematic.blocks.size() > plugin.cfg.schematicMaxBlocks) {
            plugin.sendMessage(p, "lobby.too-many-blocks",
                    "blocks", String.format(Locale.US, "%,d", schematic.blocks.size()),
                    "max", String.valueOf(plugin.cfg.schematicMaxBlocks));
            return false;
        }
        Location target = here ? p.getLocation() : plugin.lobbyLocation();
        if (target == null) target = p.getLocation();
        int minX = target.getBlockX() - schematic.originX;
        int minY = target.getBlockY() - schematic.originY;
        int minZ = target.getBlockZ() - schematic.originZ;
        String[] result = restore(p, schematic, target.getWorld(),
                minX, minY, minZ);
        if (result == null) return false;
        plugin.playSound(p, "lobby-setup");
        plugin.sendMessage(p, "lobby.import-done", "name", name,
                "blocks", result[0], "backup", result[1]);
        return true;
    }
}
