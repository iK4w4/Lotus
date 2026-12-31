package io.github.ik4w4.lotus.world;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure lobby template geometry. No Bukkit types: a template is a list of
 * blocks relative to the spawn block (feet at dy=0, floor top at dy=-1),
 * each tagged with a palette role (surface/subsurface/core/trim/accent/
 * path). The Bukkit layer resolves roles to materials from config, so
 * size, depth and every material are config, never hardcoded blocks.
 *
 * Templates (size = radius in blocks from the centre):
 *   void-island  disc on top, tapered cone underneath (floating island)
 *   flat         square slab, side 2*size+1
 *   platform     round disc slab
 *   none         no blocks (spawn/protection/hologram only)
 * Depth = total layers including the floor top (void-island: cone
 * layers below the top count toward depth, radius shrinks by 1/layer).
 * Surface roles: edge = trim, centre cross = path, centre = accent
 * (spawn marker), everything else = surface.
 */
public final class LobbyTemplate {
    private LobbyTemplate() { }

    public static final String VOID_ISLAND = "void-island";
    public static final String FLAT = "flat";
    public static final String PLATFORM = "platform";
    public static final String NONE = "none";

    public static final List<String> TEMPLATES = Collections.unmodifiableList(
            Arrays.asList(VOID_ISLAND, FLAT, PLATFORM, NONE));
    public static final List<String> ROLES = Collections.unmodifiableList(
            Arrays.asList("surface", "subsurface", "core", "trim",
                    "accent", "path"));
    public static final List<String> PALETTES = Collections.unmodifiableList(
            Arrays.asList("lotus", "classic", "desert", "nether", "end",
                    "custom"));
    /** Protection keys the wizard/commands can toggle (config names). */
    public static final List<String> PROTECTION_KEYS =
            Collections.unmodifiableList(Arrays.asList(
                    "break", "place", "interact", "bucket", "pvp",
                    "mob-damage", "damage", "hunger", "fall-damage",
                    "environment-damage", "explosions", "pistons", "fluid",
                    "fire", "mob-spawn", "item-drop", "item-pickup"));
    /** "damage" is a group toggle over these real config keys. */
    public static final List<String> DAMAGE_GROUP =
            Collections.unmodifiableList(Arrays.asList(
                    "mob-damage", "fall-damage", "environment-damage"));

    public static final class Block {
        public final int dx, dy, dz;
        public final String role;
        public Block(int dx, int dy, int dz, String role) {
            this.dx = dx; this.dy = dy; this.dz = dz; this.role = role;
        }
    }

    /** Canonical template name, or null when unknown. Aliases accepted. */
    public static String normalize(String name) {
        if (name == null) return null;
        String n = name.trim().toLowerCase(Locale.ROOT)
                .replace('_', '-').replace(' ', '-');
        if (n.equals("void") || n.equals("island")
                || n.equals("voidisland")) return VOID_ISLAND;
        return TEMPLATES.contains(n) ? n : null;
    }

    public static String normalizePalette(String name) {
        if (name == null) return null;
        String n = name.trim().toLowerCase(Locale.ROOT);
        return PALETTES.contains(n) ? n : null;
    }

    /** Next entry in a cycle list (wraps); unknown current -> first. */
    public static String cycle(List<String> list, String current, int step) {
        int idx = list.indexOf(current);
        if (idx < 0) return list.get(0);
        int next = (idx + step) % list.size();
        if (next < 0) next += list.size();
        return list.get(next);
    }

    public static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String surfaceRole(int dx, int dz, boolean edge) {
        if (dx == 0 && dz == 0) return "accent";
        if (edge) return "trim";
        if (dx == 0 || dz == 0) return "path";
        return "surface";
    }

    /**
     * All blocks of a template. Size/depth are clamped to >= 1 here;
     * config min/max and the max-blocks safety cap are the caller's job
     * (checked with {@link #count} before anything is placed).
     */
    public static List<Block> blocks(String template, int size, int depth) {
        String type = normalize(template);
        List<Block> out = new ArrayList<Block>();
        if (type == null || type.equals(NONE)) return out;
        int r = Math.max(1, size);
        int layers = Math.max(1, depth);
        if (type.equals(FLAT)) {
            for (int dy = -1; dy >= -layers; dy--) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        String role;
                        if (dy == -1) {
                            role = surfaceRole(dx, dz,
                                    Math.abs(dx) == r || Math.abs(dz) == r);
                        } else if (dy == -2) {
                            role = "subsurface";
                        } else {
                            role = "core";
                        }
                        out.add(new Block(dx, dy, dz, role));
                    }
                }
            }
            return out;
        }
        // Disc top shared by platform and void-island.
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int dist2 = dx * dx + dz * dz;
                if (dist2 > r * r) continue;
                boolean edge = r < 2 || dist2 > (r - 1) * (r - 1);
                out.add(new Block(dx, -1, dz, surfaceRole(dx, dz, edge)));
            }
        }
        if (type.equals(PLATFORM)) {
            for (int dy = -2; dy >= -layers; dy--) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (dx * dx + dz * dz > r * r) continue;
                        out.add(new Block(dx, dy, dz, "core"));
                    }
                }
            }
            return out;
        }
        // void-island cone: radius shrinks by 1 per layer below the top.
        for (int k = 1; k < layers; k++) {
            int radius = r - k;
            if (radius < 0) break;
            int dy = -1 - k;
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx * dx + dz * dz > radius * radius) continue;
                    String role = k == 1 ? "subsurface" : "core";
                    if (radius == 0) role = "accent"; // island tip
                    out.add(new Block(dx, dy, dz, role));
                }
            }
        }
        return out;
    }

    /** Exact block count (builds the list; sizes are config-capped). */
    public static int count(String template, int size, int depth) {
        return blocks(template, size, depth).size();
    }

    /** Role -> block count, in ROLES order, zero roles included. */
    public static Map<String, Integer> roleCounts(String template,
                                                  int size, int depth) {
        Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
        for (String role : ROLES) counts.put(role, 0);
        for (Block b : blocks(template, size, depth)) {
            counts.put(b.role, counts.get(b.role) + 1);
        }
        return counts;
    }

    /**
     * Bounding box {minDx,minDy,minDz,maxDx,maxDy,maxDz} of a template,
     * or of the square backup/export region when template is none/null.
     * The backup snapshot always covers this whole box (air included),
     * so undo restores exactly what was there before generation.
     */
    public static int[] bounds(String template, int size, int depth) {
        int r = Math.max(1, size);
        int layers = Math.max(1, depth);
        String type = normalize(template);
        if (type == null || type.equals(NONE)) {
            return new int[]{-r, -layers, -r, r, -1, r};
        }
        List<Block> blocks = blocks(type, r, layers);
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE,
                minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE,
                maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (Block b : blocks) {
            minX = Math.min(minX, b.dx); maxX = Math.max(maxX, b.dx);
            minY = Math.min(minY, b.dy); maxY = Math.max(maxY, b.dy);
            minZ = Math.min(minZ, b.dz); maxZ = Math.max(maxZ, b.dz);
        }
        return new int[]{minX, minY, minZ, maxX, maxY, maxZ};
    }

    /** Volume of a bounds box (snapshot size, air included). */
    public static long volume(int[] bounds) {
        long x = (long) bounds[3] - bounds[0] + 1;
        long y = (long) bounds[4] - bounds[1] + 1;
        long z = (long) bounds[5] - bounds[2] + 1;
        return x * y * z;
    }

    /**
     * NPC ring slot: {dx, dz, yaw} for NPC index of count around the
     * spawn, facing the centre. Slot 0 is north (0,-radius, yaw 0 =
     * facing south/centre); slots go clockwise seen from above.
     */
    public static double[] ringSlot(int index, int count, double radius) {
        int n = Math.max(1, count);
        double theta = 2 * Math.PI * ((index % n + n) % n) / n;
        double dx = radius * Math.sin(theta);
        double dz = -radius * Math.cos(theta);
        double yaw = Math.toDegrees(theta);
        if (yaw > 180) yaw -= 360;
        return new double[]{dx, dz, yaw};
    }

    /** Y of hologram line index (0 = top line) below the anchor. */
    public static double hologramLineY(double anchorY, int index,
                                       double spacing) {
        return anchorY - index * Math.max(0.05, spacing);
    }

    /** Schematic/backup file names: a-z 0-9 _ -, 1..48 chars. */
    public static boolean validFileName(String name) {
        if (name == null || name.isEmpty() || name.length() > 48) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '-')) return false;
        }
        return true;
    }
}
