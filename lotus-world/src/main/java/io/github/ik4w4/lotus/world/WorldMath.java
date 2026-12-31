package io.github.ik4w4.lotus.world;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Pure logic: claims, RTP bounds, home limits, chat/sidebar text, hex
 * colours, placeholder rendering and config value validation. No Bukkit
 * types here, so WorldLogicTest can run it standalone. Tested.
 */
public final class WorldMath {
    private WorldMath() { }

    public static final class ClaimBox {
        public final int minX, maxX, minZ, maxZ;
        public ClaimBox(int x1, int z1, int x2, int z2) {
            minX = Math.min(x1, x2); maxX = Math.max(x1, x2);
            minZ = Math.min(z1, z2); maxZ = Math.max(z1, z2);
        }
        public int width() { return maxX - minX + 1; }
        public int depth() { return maxZ - minZ + 1; }
        public long area() { return (long) width() * depth(); }
        public boolean contains(int x, int z) {
            return x >= minX && x <= maxX && z >= minZ && z <= maxZ;
        }
        public boolean overlaps(ClaimBox o) {
            return minX <= o.maxX && maxX >= o.minX && minZ <= o.maxZ && maxZ >= o.minZ;
        }
        /** Overlap test with a separation buffer around the other box. */
        public boolean overlapsBuffered(ClaimBox o, int buffer) {
            int b = Math.max(0, buffer);
            return minX <= o.maxX + b && maxX >= o.minX - b
                    && minZ <= o.maxZ + b && maxZ >= o.minZ - b;
        }
        /**
         * True when this XZ box intersects a circle (lobby protection
         * radius around spawn). Claims span full height, so Y is
         * ignored: corner-only checks let a box straddle the lobby
         * with both corners outside it.
         */
        public boolean intersectsCircleXZ(double cx, double cz,
                                          double radius) {
            if (!(radius >= 0)) return false;
            double nearestX = Math.max(minX, Math.min(maxX + 1.0, cx));
            double nearestZ = Math.max(minZ, Math.min(maxZ + 1.0, cz));
            double dx = cx - nearestX, dz = cz - nearestZ;
            return dx * dx + dz * dz <= radius * radius;
        }
        /** Within buffer blocks of this box (piston/fluid grief guard). */
        public boolean withinBuffer(int x, int z, int buffer) {
            return x >= minX - buffer && x <= maxX + buffer
                    && z >= minZ - buffer && z <= maxZ + buffer;
        }
    }

    // ---- claim automation zones (hopper/dispenser/dropper) ----
    // A zone is the claim owner's UUID string, or null for known
    // wilderness. ZONE_UNKNOWN: the inventory has no physical
    // location we can resolve (custom/virtual holder).
    // ZONE_CONFLICT: one inventory (double chest) straddles two
    // different owners' claims, so no single owner governs it.
    public static final String ZONE_UNKNOWN = "?";
    public static final String ZONE_CONFLICT = "!conflict";

    private static boolean isClaimZone(String zone) {
        return zone != null && !ZONE_UNKNOWN.equals(zone);
    }

    /**
     * Hopper-style inventory transfer (InventoryMoveItemEvent,
     * InventoryPickupItemEvent) crossing a claim border. Automation
     * has no player identity, so ownership is the only trust signal:
     * allowed when no claim is involved (wilderness/unknown both
     * sides) or both sides sit in claims of the SAME owner (one
     * claim, or two adjacent claims of one owner). Blocked when
     * items would leave a claim to wilderness/another owner/unknown,
     * enter a claim from outside it, or move between two owners'
     * claims - the hopper-under-the-chest theft and junk-insertion
     * vectors. Trusted players do not extend to automation: a
     * trusted neighbour's cross-border hopper line is blocked too
     * (claim.automation-protection: false lifts the whole rule).
     */
    public static boolean automationMoveBlocked(String fromZone,
                                                String toZone) {
        if (!isClaimZone(fromZone) && !isClaimZone(toZone)) return false;
        return fromZone == null || !fromZone.equals(toZone);
    }

    /**
     * Dispenser/dropper/crafter firing into the block it faces
     * (BlockDispenseEvent). Destination-protecting, like the fluid
     * and spread rules: blocked only when the target block is in a
     * claim whose owner differs from the dispenser's claim owner
     * (wilderness dispenser firing in, or claim A firing into claim
     * B: arrows, lava, TNT, junk). A claim owner's own dropper
     * ejecting into wilderness stays allowed - wilderness has no
     * protection to violate and border item outputs depend on it.
     */
    public static boolean automationDispenseBlocked(String fromZone,
                                                    String toZone) {
        if (!isClaimZone(toZone)) return false;
        return fromZone == null || !fromZone.equals(toZone);
    }

    /**
     * Zone of an inventory spanning two locations (double chest):
     * a claimed half governs over a wilderness half, two different
     * owners conflict, two wilderness halves stay wilderness.
     */
    public static String combineZones(String a, String b) {
        if (a == null) return b;
        if (b == null || a.equals(b)) return a;
        if (ZONE_UNKNOWN.equals(a)) return b;
        if (ZONE_UNKNOWN.equals(b)) return a;
        return ZONE_CONFLICT;
    }

    /** Null = valid, else error key. Sides between minSide and maxSide. */
    public static String validateClaim(ClaimBox b, int minSide, int maxSide) {
        if (b.width() < minSide || b.depth() < minSide) return "too-small";
        if (b.width() > maxSide || b.depth() > maxSide) return "too-big";
        return null;
    }

    /**
     * Base claim cost (normal preset): area x cost-per-block. The caller
     * scales this TOTAL by the difficulty claimCost multiplier; the
     * scaled amount is what is charged and stored on the claim.
     */
    public static long claimCost(ClaimBox b, long costPerBlock) {
        long per = Math.max(0, costPerBlock);
        long area = b.area();
        if (per > 0 && area > Long.MAX_VALUE / per) return Long.MAX_VALUE;
        return area * per;
    }

    /**
     * Refund on remove: percent of the stored paid cost, floored.
     * 16x16 at 1/block = 256 paid, 50% -> 128. Bought at a scaled cost
     * (e.g. 384 on hard, claimCost x1.5), refund is 50% of 384 = 192:
     * current preset is never re-applied to an existing claim.
     */
    public static long claimRefund(long cost, int refundPercent) {
        if (cost <= 0) return 0;
        return cost * Math.max(0, Math.min(100, refundPercent)) / 100;
    }

    /**
     * Random RTP point in annulus [minRadius, radius] around center.
     * Returns {x,z}. Distance from center is within bounds by construction:
     * r = min + sqrt(u)*(radius-min) keeps r in [min, radius].
     */
    public static int[] rtpPoint(Random random, int centerX, int centerZ,
                                 int minRadius, int radius) {
        double angle = random.nextDouble() * Math.PI * 2;
        double r = minRadius + Math.sqrt(random.nextDouble())
                * Math.max(0, radius - minRadius);
        return new int[] {
            centerX + (int) Math.round(Math.cos(angle) * r),
            centerZ + (int) Math.round(Math.sin(angle) * r) };
    }

    public static boolean rtpInBounds(int x, int z, int centerX, int centerZ,
                                      int minRadius, int radius) {
        double d = Math.hypot(x - centerX, z - centerZ);
        return d >= minRadius - 1 && d <= radius + 1;
    }

    /**
     * Attempt-stratified RTP point: each retry rotates by the golden
     * angle (~137.5 deg) and steps through radius bands, so attempts
     * spread over the whole annulus instead of clustering where the
     * first random roll landed (e.g. all inside one ocean). Still
     * random per search; distance stays in [minRadius, radius].
     */
    public static int[] rtpPointAttempt(Random random, int centerX,
            int centerZ, int minRadius, int radius, int attempt) {
        double angle = random.nextDouble() * Math.PI * 2
                + Math.max(0, attempt) * 2.399963229728653;
        int bands = 5;
        double u = ((Math.max(0, attempt) % bands) + random.nextDouble())
                / bands;
        double r = minRadius + Math.sqrt(u)
                * Math.max(0, radius - minRadius);
        return new int[] {
            centerX + (int) Math.round(Math.cos(angle) * r),
            centerZ + (int) Math.round(Math.sin(angle) * r) };
    }

    /** 8-way compass for a delta (Minecraft: north = -z, east = +x). */
    public static String direction8(double dx, double dz) {
        if (dx == 0 && dz == 0) return "here";
        String[] names = {"south", "south-west", "west", "north-west",
                "north", "north-east", "east", "south-east"};
        double deg = Math.toDegrees(Math.atan2(-dx, dz));
        int idx = (int) Math.round(deg / 45.0) & 7;
        return names[idx];
    }

    /** 850 -> "850m", 8400 -> "8.4km", 12000 -> "12km". */
    public static String formatDistance(double blocks) {
        long b = Math.round(Math.abs(blocks));
        if (b < 1000) return b + "m";
        double km = b / 1000.0;
        return (km == Math.rint(km) ? String.valueOf((long) km)
                : String.format(java.util.Locale.US, "%.1f", km)) + "km";
    }

    /** "DEEP_DARK"/"minecraft:plains" -> "Deep Dark"/"Plains". */
    public static String prettyBiome(String name) {
        if (name == null || name.isEmpty()) return "Unknown";
        String s = name;
        int colon = s.lastIndexOf(':');
        if (colon >= 0) s = s.substring(colon + 1);
        String[] parts = s.toLowerCase(java.util.Locale.ROOT).split("_");
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(Character.toUpperCase(part.charAt(0)))
               .append(part.substring(1));
        }
        return out.length() == 0 ? "Unknown" : out.toString();
    }

    /** 45 -> "45s", 65 -> "1m 05s", 3720 -> "1h 02m". */
    public static String formatDuration(long seconds) {
        long s = Math.max(0, seconds);
        if (s < 60) return s + "s";
        if (s < 3600) return (s / 60) + "m "
                + String.format(java.util.Locale.US, "%02ds", s % 60);
        return (s / 3600) + "h "
                + String.format(java.util.Locale.US, "%02dm", (s % 3600) / 60);
    }

    /** Search progress bar, e.g. progressBar(40, 10) = 4 filled of 10. */
    public static String progressBar(int percent, int width) {
        int w = Math.max(1, width);
        int filled = (int) Math.round(
                Math.max(0, Math.min(100, percent)) * w / 100.0);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < w; i++) out.append(i < filled ? '\u25a0' : '\u25a1');
        return out.toString();
    }

    /**
     * Ground that is never a safe landing, by material/block name
     * (upper-case Bukkit name or lower-case registry path both work):
     * fluids, damage blocks, powder snow, dripstone, wither rose and
     * any leaves (treetop landings strand players).
     */
    public static boolean unsafeRtpGround(String name) {
        if (name == null) return true;
        String n = name.toUpperCase(java.util.Locale.ROOT);
        int colon = n.lastIndexOf(':');
        if (colon >= 0) n = n.substring(colon + 1);
        if (n.endsWith("_LEAVES") || n.equals("LEAVES")) return true;
        switch (n) {
            case "LAVA": case "WATER": case "MAGMA_BLOCK": case "CACTUS":
            case "FIRE": case "SOUL_FIRE": case "CAMPFIRE":
            case "SOUL_CAMPFIRE": case "SWEET_BERRY_BUSH":
            case "POWDER_SNOW": case "POINTED_DRIPSTONE":
            case "WITHER_ROSE": case "END_PORTAL": case "NETHER_PORTAL":
            case "VOID_AIR": case "CAVE_AIR": case "AIR":
                return true;
            default:
                return false;
        }
    }

    /** True when every neighbour height is within maxDiff of centre. */
    public static boolean rtpSlopeOk(int centerY, int[] neighbourYs,
                                     int maxDiff) {
        for (int y : neighbourYs) {
            if (Math.abs(y - centerY) > Math.max(0, maxDiff)) return false;
        }
        return true;
    }

    /** Highest limit whose permission flag is set; flags parallel to limits. */
    public static int homeLimit(boolean[] hasPermission, int[] limits, int fallback) {
        int best = Math.max(0, fallback);
        for (int i = 0; i < limits.length && i < hasPermission.length; i++) {
            if (hasPermission[i]) best = Math.max(best, limits[i]);
        }
        return best;
    }

    /**
     * Immutable per-player chat state, captured on the main thread
     * (name, level, rank prefix, placeholder values: coins, ping,
     * world, online count, ...). AsyncPlayerChatEvent fires off the
     * main thread, where reading any of that from Bukkit/Core state
     * is unsafe, so the async handler renders ONLY from this snapshot
     * plus the immutable config snapshot. The values map is copied
     * and unmodifiable: later main-thread changes never leak into a
     * snapshot an async chat thread is reading.
     */
    public static final class ChatSnapshot {
        public final Map<String, String> values;
        public final int level;
        public final String rankPrefix;
        public final String name;

        public ChatSnapshot(Map<String, String> values, int level,
                            String rankPrefix, String name) {
            this.values = values == null
                    ? Collections.<String, String>emptyMap()
                    : Collections.unmodifiableMap(
                            new HashMap<String, String>(values));
            this.level = level;
            this.rankPrefix = rankPrefix == null ? "" : rankPrefix;
            this.name = name == null ? "" : name;
        }
    }

    /**
     * Render the AsyncPlayerChatEvent format string from a snapshot.
     * Pure and thread-safe: no Bukkit/Core state is touched, so the
     * async chat thread may call this directly. Same pipeline the
     * old on-thread renderer used: placeholders, colourise, then
     * {message} -> %2$s with literal % escaped. Null snapshot ->
     * null (caller leaves the vanilla format untouched rather than
     * reading player state off-thread to fill the gap).
     */
    public static String renderChatFormat(String template,
                                          ChatSnapshot snapshot) {
        if (snapshot == null) return null;
        String rendered = renderPlaceholders(template, snapshot.values);
        return chatFormat(colorize(rendered), snapshot.level,
                colorize(snapshot.rankPrefix), snapshot.name);
    }

    /** Chat format: {level} {rank} {name} {message}; % escaped for setFormat. */
    public static String chatFormat(String template, int level, String rankPrefix,
                                    String name) {
        String out = template.replace("{level}", String.valueOf(level))
                .replace("{rank}", rankPrefix == null ? "" : rankPrefix)
                .replace("{name}", name)
                .replace("{player}", name)
                .replace("{message}", "%2$s");
        // Escape literal % not part of %2$s, and name is %1$s slot
        out = out.replace("%2$s", "\u0001").replace("%", "%%")
                .replace("\u0001", "%2$s");
        return out;
    }

    /** Tab sort team name: heavier rank sorts first (00 = top). */
    public static String tabTeamName(int weight, int maxWeight) {
        int idx = Math.max(0, Math.min(99, maxWeight - weight));
        return "lotus" + (idx < 10 ? "0" : "") + idx;
    }

    // ---- nametags + rank resolution (pure) ----

    /** Classic-tier team prefix/suffix cap; modern accepts it too. */
    public static final int TEAM_TEXT_MAX = 64;

    /**
     * Scoreboard team for one (rank, level) pair. Vanilla sorts the
     * tab list by team name, then player name, and renders the team
     * prefix/suffix around the name above the head - so one team per
     * rank+level gives the SkyBlock nametag AND the tab order from
     * the same entry. rankOrdinal is the rank's place when ranks are
     * sorted by weight descending (0 = heaviest, owner on top no
     * matter how the weights are spaced); level is inverted so a
     * higher level sorts first inside one rank. A 4-hex hash of the
     * prefix/suffix separates players whose rendered text differs
     * (custom format with {coins}, a rank prefix edit) into their
     * own team instead of fighting over one team's prefix; identical
     * text hashes identically, so the default format still shares
     * one team per rank+level. 14 chars, inside the classic 16-char
     * team-name limit on both tiers.
     */
    public static String nametagTeamName(int rankOrdinal, int level,
                                         String prefix, String suffix) {
        int ord = Math.max(0, Math.min(99, rankOrdinal));
        int inv = 999 - Math.max(0, Math.min(999, level));
        int hash = ((prefix == null ? "" : prefix) + "\u0001"
                + (suffix == null ? "" : suffix)).hashCode() & 0xffff;
        return "lotus" + pad(ord, 2) + pad(inv, 3)
                + padHex(hash);
    }

    private static String padHex(int value) {
        String s = Integer.toHexString(value);
        StringBuilder sb = new StringBuilder(4);
        for (int i = s.length(); i < 4; i++) sb.append('0');
        return sb.append(s).toString();
    }

    private static String pad(int value, int width) {
        String s = String.valueOf(value);
        StringBuilder sb = new StringBuilder(width);
        for (int i = s.length(); i < width; i++) sb.append('0');
        return sb.append(s).toString();
    }

    /**
     * Split a nametag format at {name}/{player} into the team
     * {prefix, suffix} vanilla renders around the real player name.
     * Placeholders render from values (level/rank/... of the tagged
     * player), colours are translated, and each side is capped at
     * TEAM_TEXT_MAX without splitting a colour sequence. No name
     * placeholder: the whole format is the prefix (a trailing space
     * is added when it does not end with one) and the suffix is "".
     */
    public static String[] nametagParts(String format,
                                        Map<String, String> values) {
        String template = format == null ? "" : format;
        int at = template.indexOf("{name}");
        int len = "{name}".length();
        int alt = template.indexOf("{player}");
        if (alt >= 0 && (at < 0 || alt < at)) {
            at = alt;
            len = "{player}".length();
        }
        String before, after;
        if (at < 0) {
            before = template;
            after = "";
            if (!before.isEmpty() && !before.endsWith(" ")) before += " ";
        } else {
            before = template.substring(0, at);
            after = template.substring(at + len);
        }
        return new String[]{
                truncateLegacy(colorize(renderPlaceholders(before, values)),
                        TEAM_TEXT_MAX),
                truncateLegacy(colorize(renderPlaceholders(after, values)),
                        TEAM_TEXT_MAX)};
    }

    /**
     * Cap legacy section-sign text at max chars without leaving a
     * dangling section sign or half a hex sequence (section-x plus
     * six section-digit pairs) at the cut, and without splitting a
     * surrogate pair. Text at/under the cap is returned unchanged.
     */
    public static String truncateLegacy(String text, int max) {
        if (text == null) return "";
        if (max <= 0) return "";
        if (text.length() <= max) return text;
        int cut = max;
        if (Character.isHighSurrogate(text.charAt(cut - 1))) cut--;
        // A section sign as the last kept char has lost its code.
        if (cut > 0 && text.charAt(cut - 1) == '\u00a7') cut--;
        // Cut inside a hex sequence: back up to before its start.
        for (int i = Math.max(0, cut - 13); i + 1 < cut; i++) {
            if (text.charAt(i) == '\u00a7'
                    && (text.charAt(i + 1) == 'x'
                            || text.charAt(i + 1) == 'X')
                    && i + 14 > cut) {
                cut = i;
                break;
            }
        }
        return text.substring(0, cut);
    }

    /**
     * Config rank assignment for one player: rank-assignments keys
     * are player names or UUIDs, matched case-insensitively (the map
     * is stored lowercased). UUID wins over name when both are set.
     * Returns the assigned rank name (lowercased) or null.
     */
    public static String assignedRank(Map<String, String> assignments,
                                      String playerName, String uuid) {
        if (assignments == null || assignments.isEmpty()) return null;
        if (uuid != null) {
            String byUuid = assignments.get(
                    uuid.trim().toLowerCase(java.util.Locale.ROOT));
            if (byUuid != null) return byUuid;
        }
        if (playerName != null) {
            return assignments.get(
                    playerName.trim().toLowerCase(java.util.Locale.ROOT));
        }
        return null;
    }

    /**
     * Winning rank index: the highest-weight rank the player holds
     * by permission OR by config assignment (assignedName, matched
     * case-insensitively against names). An assignment never demotes
     * a heavier permission rank, and a heavier assignment beats a
     * lighter permission rank. Nobody qualifies: the lowest-weight
     * rank is the fallback. Ties keep the earliest index. -1 when
     * there are no ranks at all.
     */
    public static int pickRank(String[] names, int[] weights,
                               boolean[] permitted, String assignedName) {
        int best = -1, lowest = -1;
        for (int i = 0; i < names.length && i < weights.length; i++) {
            if (lowest < 0 || weights[i] < weights[lowest]) lowest = i;
            boolean held = i < permitted.length && permitted[i];
            if (!held && assignedName != null && names[i] != null
                    && names[i].equalsIgnoreCase(assignedName.trim())) {
                held = true;
            }
            if (held && (best < 0 || weights[i] > weights[best])) best = i;
        }
        return best >= 0 ? best : lowest;
    }

    /**
     * Replace {key} placeholders from the map. Unknown placeholders are left
     * untouched so a typo stays visible instead of silently vanishing.
     * Values are inserted literally (no recursive expansion).
     */
    public static String renderPlaceholders(String template,
                                            Map<String, String> values) {
        if (template == null) return "";
        if (values == null || values.isEmpty()) return template;
        StringBuilder out = new StringBuilder(template.length() + 16);
        int i = 0;
        while (i < template.length()) {
            char c = template.charAt(i);
            if (c == '{') {
                int end = template.indexOf('}', i + 1);
                if (end > i + 1) {
                    String key = template.substring(i + 1, end);
                    String value = values.get(key);
                    if (value != null) {
                        out.append(value);
                        i = end + 1;
                        continue;
                    }
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    /**
     * Sidebar lines with placeholders filled. Blank lines and exact
     * duplicates are made unique (scoreboard entries are keyed by text, so
     * duplicates would collapse into one line): blanks become growing
     * "&r" runs (invisible reset codes; spaces-only entries can be
     * trimmed away by the server/client and collapse), duplicates get
     * trailing reset codes, which render invisibly.
     */
    public static List<String> renderLines(List<String> template,
                                           Map<String, String> values) {
        List<String> out = new ArrayList<String>();
        Set<String> seen = new HashSet<String>();
        int blanks = 0;
        for (String line : template) {
            String s = renderPlaceholders(line, values);
            if (s.trim().isEmpty()) {
                blanks++;
                StringBuilder pad = new StringBuilder();
                for (int i = 0; i < blanks; i++) pad.append("&r");
                s = pad.toString();
            }
            while (seen.contains(s)) s = s + "\u00a7r";
            seen.add(s);
            out.add(s);
        }
        return out;
    }

    /**
     * Final sidebar entries (already colourised/truncated) made unique.
     * Colourising can merge lines that differed only in "&" vs section-sign
     * codes, and truncation can merge long lines, so uniqueness is enforced
     * again on the exact strings handed to the scoreboard. Blank or
     * spaces-only entries become growing section-sign-r runs, duplicates
     * get trailing reset codes; both render invisibly, look unchanged.
     */
    public static List<String> uniqueEntries(List<String> entries) {
        List<String> out = new ArrayList<String>();
        Set<String> seen = new HashSet<String>();
        int blanks = 0;
        for (String entry : entries) {
            String text = entry == null ? "" : entry;
            if (text.trim().isEmpty()) {
                blanks++;
                StringBuilder pad = new StringBuilder();
                for (int i = 0; i < blanks; i++) pad.append("\u00a7r");
                text = pad.toString();
            }
            String candidate = text;
            int suffix = 0;
            while (seen.contains(candidate)) {
                suffix++;
                String base = text.length() > 60
                        ? text.substring(0, 60) : text;
                StringBuilder sb = new StringBuilder(base);
                for (int i = 0; i < suffix; i++) sb.append("\u00a7r");
                candidate = sb.toString();
            }
            seen.add(candidate);
            out.add(candidate);
        }
        return out;
    }


    // ---- Sidebar design (shared Paper + Fabric/NeoForge) ----
    // Remake 2026-12-31 (docs/SIDEBAR-20261231.md, Candidate B):
    // Fabric AETHER SMP content (date, location marker, purse,
    // level, players, ping, objective, footer) with Hypixel
    // blank-line rhythm instead of heavy separators. Rank joins
    // the identity block; players+ping share one line; the
    // objective line IS the live daily state (no dead header);
    // level carries no brackets. 12 lines, blanks separate the
    // four blocks: where / who / server / objective+footer.

    /** Default sidebar template; placeholders in both platforms. */
    public static List<String> sidebarTemplate() {
        List<String> lines = new ArrayList<String>();
        lines.add("&7{date} &8\u00b7 &7{time}");
        lines.add("&f\u23e3 &a{world}");
        lines.add("");
        lines.add("&7Purse: &6&l{coins_sidebar} &6Coins");
        lines.add("&7Level: &6&l{level}");
        lines.add("&7Rank: {rank}");
        lines.add("");
        lines.add("&7Players: &a{online} &8\u00b7 &7Ping: "
                + "{ping_colored} &7ms");
        lines.add("");
        lines.add("{objective}");
        lines.add("");
        lines.add("&e/lotus menu");
        return lines;
    }

    /**
     * Sidebar purse: exact comma number below 100M (the Fabric
     * comma purse), floored compact at/above it so the panel
     * never widens for a rich purse and never overstates.
     */
    public static String sidebarPurse(long amount) {
        long abs = amount < 0L ? -amount : amount;
        if (abs < 100000000L || amount == Long.MIN_VALUE) {
            return groupThousands(amount);
        }
        String[] suffix = {"M", "B", "T", "Q"};
        long unit = 1000000L;
        int i = 0;
        while (i < suffix.length - 1 && abs >= unit * 1000L) {
            unit *= 1000L;
            i++;
        }
        long whole = abs / unit;
        long frac = (abs % unit) * 100L / unit;
        StringBuilder out = new StringBuilder();
        if (amount < 0L) out.append('-');
        out.append(whole);
        if (frac > 0L) {
            out.append('.');
            if (frac < 10L) out.append('0');
            out.append(frac);
            while (out.charAt(out.length() - 1) == '0') {
                out.deleteCharAt(out.length() - 1);
            }
        }
        return out.append(suffix[i]).toString();
    }

    private static String groupThousands(long amount) {
        String digits = Long.toString(
                amount < 0L ? -amount : amount);
        StringBuilder out = new StringBuilder();
        if (amount < 0L) out.append('-');
        for (int i = 0; i < digits.length(); i++) {
            if (i > 0 && (digits.length() - i) % 3 == 0) {
                out.append(',');
            }
            out.append(digits.charAt(i));
        }
        return out.toString();
    }

    /** Ping value coloured by quality (Fabric ping_colored). */
    public static String pingColored(int ping) {
        String color = ping < 80 ? "&a" : ping < 160 ? "&e"
                : ping < 250 ? "&6" : "&c";
        return color + Math.max(0, ping);
    }

    /** Display name for a world/dimension id, both platforms. */
    public static String worldDisplayName(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "Overworld";
        String name = raw.trim();
        int colon = name.indexOf(':');
        if (colon >= 0) name = name.substring(colon + 1);
        if (name.equals("world") || name.equals("overworld")) {
            return "Overworld";
        }
        if (name.equals("world_nether")
                || name.equals("the_nether")) {
            return "Nether";
        }
        if (name.equals("world_the_end")
                || name.equals("the_end")) {
            return "The End";
        }
        if (name.equalsIgnoreCase("lobby")) return "Lobby";
        return name.replace('_', ' ');
    }

    /**
     * Fixed invisible scoreboard entry key for sidebar line i
     * (0..14): colour codes only, so the visible text can ride
     * on the line team's prefix and update in place with no
     * remove/create flicker. Duplicate separator lines are fine:
     * keys differ even when text matches.
     */
    public static String sidebarEntryKey(int index) {
        int i = Math.max(0, Math.min(14, index));
        return "\u00a7" + "0123456789abcde".charAt(i) + "\u00a7r";
    }

    /** Team carrying sidebar line i's text as its prefix. */
    public static String sidebarTeamName(int index) {
        return "lotus_sb_" + Math.max(0, Math.min(14, index));
    }

    /** Legacy sidebar signature kept for compatibility; delegates. */
    public static List<String> sidebarLines(List<String> template, String purse,
            int level, int players, int ping, String world) {
        Map<String, String> values = new java.util.HashMap<String, String>();
        values.put("purse", purse);
        values.put("coins", purse);
        values.put("level", String.valueOf(level));
        values.put("players", String.valueOf(players));
        values.put("online", String.valueOf(players));
        values.put("ping", String.valueOf(ping));
        values.put("world", world);
        return renderLines(template, values);
    }

    /** Daily streak: same day = -1 (already claimed), yesterday = +1, else 1. */
    public static int nextStreak(long lastDay, long today, int streak) {
        if (lastDay == today) return -1;
        if (lastDay == today - 1) return streak + 1;
        return 1;
    }

    /** Base daily reward (normal preset); caller scales by coins. */
    public static long dailyReward(List<Long> rewards, int streakDay) {
        if (rewards == null || rewards.isEmpty()) return 0;
        int idx = Math.min(Math.max(1, streakDay), rewards.size()) - 1;
        return Math.max(0, rewards.get(idx));
    }

    /**
     * Daily reward from a day->coins table: exact day wins, otherwise the
     * highest configured day at or below the streak, otherwise the list
     * reward. Negative table values are treated as 0.
     */
    public static long dailyRewardTable(Map<Integer, Long> table,
                                        List<Long> rewards, int streakDay) {
        if (table == null || table.isEmpty()) return dailyReward(rewards, streakDay);
        Long exact = table.get(streakDay);
        if (exact != null) return Math.max(0, exact.longValue());
        int bestDay = -1;
        long best = 0;
        for (Map.Entry<Integer, Long> e : table.entrySet()) {
            int day = e.getKey().intValue();
            if (day >= 1 && day <= streakDay && day > bestDay) {
                bestDay = day;
                best = Math.max(0, e.getValue().longValue());
            }
        }
        if (bestDay > 0) return best;
        return dailyReward(rewards, streakDay);
    }

    // ---- welcome / commands text selection (pure) ----

    /**
     * Welcome chat key for the join message. Lobby set (and the lobby
     * feature on): the lobby/NPC text. Lobby unset: menu + RTP text
     * with no SURVIVAL NPC claim - there is no lobby to hold one.
     */
    public static String welcomeMessageKey(boolean lobbySet) {
        return lobbySet ? "lobby.welcome" : "lobby.welcome-no-lobby";
    }

    /** Welcome title subtitle matching {@link #welcomeMessageKey}. */
    public static String welcomeSubtitle(boolean lobbySet,
                                         String lobbySubtitle,
                                         String noLobbySubtitle) {
        String chosen = lobbySet ? lobbySubtitle : noLobbySubtitle;
        return chosen == null ? "" : chosen;
    }

    /**
     * /lotus commands lines: the player list always, the admin list
     * appended only for an admin sender (lotus.admin / lotus.world.admin
     * / op, decided by the caller). Players never see admin usage.
     * Null lists count as empty; the result is a fresh list.
     */
    public static List<String> commandsLines(List<String> playerLines,
                                             List<String> adminLines,
                                             boolean adminSender) {
        List<String> out = new ArrayList<String>();
        if (playerLines != null) out.addAll(playerLines);
        if (adminSender && adminLines != null) out.addAll(adminLines);
        return out;
    }

    // ---- colours: & codes and &#RRGGBB hex ----

    private static boolean isColorCode(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                || (c >= 'k' && c <= 'o') || c == 'r'
                || (c >= 'A' && c <= 'F') || (c >= 'K' && c <= 'O') || c == 'R';
    }

    private static boolean isHexDigit(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                || (c >= 'A' && c <= 'F');
    }

    /** True for exactly 6 hex digits (the part after &#). */
    public static boolean isHexColor(String s) {
        if (s == null || s.length() != 6) return false;
        for (int i = 0; i < 6; i++) if (!isHexDigit(s.charAt(i))) return false;
        return true;
    }

    /**
     * Translate & colour codes and &#RRGGBB hex to legacy section-sign
     * sequences (hex becomes the §x§R§R§G§G§B§B form both tiers render).
     * Invalid sequences are left exactly as written. Null -> "".
     */
    public static String colorize(String text) {
        if (text == null) return "";
        StringBuilder out = new StringBuilder(text.length() + 16);
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '&' && i + 1 < text.length()) {
                if (text.charAt(i + 1) == '#' && i + 8 <= text.length()
                        && isHexColor(text.substring(i + 2, i + 8))) {
                    out.append("\u00a7x");
                    for (int j = i + 2; j < i + 8; j++) {
                        out.append('\u00a7')
                           .append(Character.toLowerCase(text.charAt(j)));
                    }
                    i += 8;
                    continue;
                }
                char code = text.charAt(i + 1);
                if (isColorCode(code)) {
                    out.append('\u00a7').append(Character.toLowerCase(code));
                    i += 2;
                    continue;
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    // ---- config value validation (pure; caller logs WARN on fallback) ----

    /** Number in [min,max] else fallback. Booleans/strings are invalid. */
    public static int intInRange(Object raw, int min, int max, int fallback) {
        if (!(raw instanceof Number)) return fallback;
        long v = ((Number) raw).longValue();
        if (v < min || v > max) return fallback;
        return (int) v;
    }

    public static long longInRange(Object raw, long min, long max, long fallback) {
        if (!(raw instanceof Number)) return fallback;
        long v = ((Number) raw).longValue();
        if (v < min || v > max) return fallback;
        return v;
    }

    public static double doubleInRange(Object raw, double min, double max,
                                       double fallback) {
        if (!(raw instanceof Number)) return fallback;
        double v = ((Number) raw).doubleValue();
        if (Double.isNaN(v) || Double.isInfinite(v) || v < min || v > max) {
            return fallback;
        }
        return v;
    }

    public static boolean boolValue(Object raw, boolean fallback) {
        return raw instanceof Boolean ? ((Boolean) raw).booleanValue() : fallback;
    }

    public static String stringValue(Object raw, String fallback) {
        return raw instanceof String ? (String) raw : fallback;
    }

    /** True when raw is present but unusable, i.e. a WARN is owed. */
    public static boolean isInvalidNumber(Object raw, double min, double max) {
        if (raw == null) return false;
        if (!(raw instanceof Number)) return true;
        double v = ((Number) raw).doubleValue();
        return Double.isNaN(v) || Double.isInfinite(v) || v < min || v > max;
    }

    /** Milliseconds left on a cooldown, 0 when ready. */
    public static long cooldownRemaining(long lastAt, long now, long cooldownMs) {
        if (cooldownMs <= 0 || lastAt <= 0) return 0;
        long left = cooldownMs - (now - lastAt);
        return left > 0 ? left : 0;
    }

    /** Whole seconds to show for a remaining cooldown, rounded up. */
    public static long cooldownSeconds(long remainingMs) {
        return remainingMs <= 0 ? 0 : (remainingMs + 999) / 1000;
    }

    /** Home names: lowercase letters/digits/_/-, 1..maxLength. */
    public static boolean validHomeName(String name, int maxLength) {
        if (name == null || name.isEmpty() || name.length() > Math.max(1, maxLength)) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '_' || c == '-')) return false;
        }
        return true;
    }

    // ---- boss (moved from LotusShop; numbers unchanged) ----

    /**
     * Boss damage credited for one hit: final damage capped at the
     * boss's remaining health, so overkill cannot inflate a
     * fighter's share past the health that actually existed.
     */
    public static double creditedBossDamage(double finalDamage,
                                            double bossHealth) {
        if (!(finalDamage > 0) || !(bossHealth > 0)) return 0.0;
        return Math.min(finalDamage, bossHealth);
    }

    /**
     * True when a fighter dealt at least minPercent of the boss:
     * the denominator is max(maxHealth, total credited player
     * damage), so healing the boss cannot mint extra qualifiers -
     * at 5% at most 20 fighters can ever qualify, however many
     * alts tap it. minPercent <= 0 = any credited damage qualifies.
     */
    public static boolean bossFighterQualifies(double damage,
            double bossMaxHealth, double totalCreditedDamage,
            double minPercent) {
        if (!(damage > 0)) return false;
        if (!(minPercent > 0)) return true;
        double pct = Math.min(100.0, minPercent);
        double denominator = Math.max(bossMaxHealth,
                totalCreditedDamage);
        if (!(denominator > 0)) return false;
        return damage * 100.0 >= denominator * pct - 1e-9;
    }

    /**
     * True when a qualified fighter may take a Crate Key from this
     * boss: the summoner always may (their cooldown started at
     * summon); anyone else only when their own boss cooldown -
     * set when they last took a boss reward, whoever summoned -
     * has elapsed. One key per player per cooldown, alt rotation
     * or not.
     */
    public static boolean bossKeyEligible(long bossLastMs, long nowMs,
            long cooldownMs, boolean summoner) {
        if (summoner) return true;
        if (bossLastMs <= 0 || cooldownMs <= 0) return true;
        return nowMs - bossLastMs >= cooldownMs;
    }

    /**
     * Damage-proportional boss split: largest-remainder
     * apportionment, so shares sum to the pool exactly before Coin
     * Boost at every pool size. (Rounding every non-top share and
     * giving the top fighter the remainder overpaid small pools:
     * pool 10 over 20 equal fighters paid 19.) Ties on the
     * fractional remainder go to the earlier index (caller sorts
     * by damage desc, so the top fighter wins ties).
     * Zero/negative damage = 0.
     */
    public static long[] splitPoolByDamage(long pool, double[] damages) {
        if (damages == null || damages.length == 0 || pool < 0) {
            return new long[0];
        }
        double total = 0.0;
        for (double d : damages) if (d > 0) total += d;
        long[] out = new long[damages.length];
        if (!(total > 0) || pool == 0) return out;
        double[] frac = new double[damages.length];
        long assigned = 0L;
        for (int i = 0; i < damages.length; i++) {
            if (!(damages[i] > 0)) continue;
            double exact = pool * damages[i] / total;
            out[i] = (long) Math.floor(exact);
            frac[i] = exact - out[i];
            assigned += out[i];
        }
        long leftover = pool - assigned;
        while (leftover > 0) {
            int best = -1;
            for (int i = 0; i < damages.length; i++) {
                if (damages[i] > 0 && frac[i] >= 0
                        && (best < 0 || frac[i] > frac[best])) {
                    best = i;
                }
            }
            if (best < 0) break;
            out[best]++;
            frac[best] = -1.0;
            leftover--;
        }
        return out;
    }

    /** Coin Boost (LotusShop perk, read optionally): floor bonus, cap +75%. */
    public static long boostedCoins(long base, double percent) {
        if (base <= 0) return 0L;
        double pct = Math.max(0.0, Math.min(75.0, percent));
        if (Double.isNaN(pct)) pct = 0.0;
        return base + (long) Math.floor(base * pct / 100.0);
    }

    /** Milliseconds of boss summon cooldown left (0 = can summon). */
    public static long bossCooldownLeftMs(long bossLastMs, long nowMs,
                                          long cooldownMinutes) {
        if (bossLastMs <= 0) return 0L;
        return Math.max(0L, bossLastMs + cooldownMinutes * 60000L - nowMs);
    }

    /**
     * GUI card lore for LotusWorld (docs/LORE-STANDARD.md), shared
     * compile-included by Paper and the Fabric/NeoForge mod so both
     * platforms show identical wording. Every builder returns the
     * full lore for one card: plain-words effect lines with exact
     * numbers (difficulty scaling is applied by the caller, which
     * passes the scaled value it will also pay/charge), one clean
     * click line, and a category footer where the card has one.
     * World has no rarity or tier system, so no card invents a
     * rarity footer or pips; the boss summon cards carry the boss
     * category footer, the dense admin lobby wizard carries none
     * (its page title is the category). Every returned line is at
     * most 32 visible characters for any input: long values fall
     * back to a shorter label or truncate. Builders are pure, so
     * rebuilding a card always gives identical lore.
     */
    public static final class Lore {
        private Lore() { }

        public static final int MAX_WIDTH = 32;
        /** Boss category footer (boss red, matching the header). */
        public static final String BOSS_FOOTER = "&c&lBOSS &7\u2022 Summon";

        /** Visible length: colour codes (&x and section-x) do not count. */
        public static int visibleLength(String line) {
            if (line == null) return 0;
            int n = 0;
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if ((c == '&' || c == '\u00a7') && i + 1 < line.length()
                        && isCodeChar(line.charAt(i + 1))) {
                    i++;
                } else {
                    n++;
                }
            }
            return n;
        }

        private static boolean isCodeChar(char c) {
            return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f')
                    || (c >= 'A' && c <= 'F') || c == 'k' || c == 'l'
                    || c == 'm' || c == 'n' || c == 'o' || c == 'r'
                    || c == 'K' || c == 'L' || c == 'M' || c == 'N'
                    || c == 'O' || c == 'R' || c == 'x' || c == 'X';
        }

        /** Plain text of a line: colour codes removed. */
        public static String stripCodes(String line) {
            if (line == null) return "";
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if ((c == '&' || c == '\u00a7') && i + 1 < line.length()
                        && isCodeChar(line.charAt(i + 1))) {
                    i++;
                } else {
                    out.append(c);
                }
            }
            return out.toString();
        }

        /**
         * Pretty display form of a raw config id / material name:
         * "void-island" / "END_STONE" / "mob-damage" read as
         * "Void Island" / "End Stone" / "Mob Damage".
         */
        public static String pretty(String raw) {
            if (raw == null || raw.trim().isEmpty()) return "";
            StringBuilder out = new StringBuilder();
            for (String word : raw.trim().replace('-', '_').split("_")) {
                if (word.isEmpty()) continue;
                if (out.length() > 0) out.append(' ');
                out.append(Character.toUpperCase(word.charAt(0)));
                if (word.length() > 1) {
                    out.append(word.substring(1)
                            .toLowerCase(java.util.Locale.ROOT));
                }
            }
            return out.toString();
        }

        /** Truncate plain text so prefix + text fits the width. */
        private static String fit(String prefix, String text) {
            String t = text == null ? "" : text;
            int room = MAX_WIDTH - visibleLength(prefix);
            if (t.length() <= room) return prefix + t;
            if (room <= 3) return prefix.substring(0,
                    Math.min(prefix.length(), MAX_WIDTH));
            return prefix + t.substring(0, room - 3) + "...";
        }

        /**
         * Last-resort width guard for lines built from unbounded
         * config values: cut at 29 visible chars plus "...", so
         * the cut is visible instead of silently wrong. Values
         * inside every config clamp never reach this.
         */
        private static String fitLine(String line) {
            if (visibleLength(line) <= MAX_WIDTH) return line;
            StringBuilder out = new StringBuilder();
            int visible = 0;
            for (int i = 0; i < line.length() && visible < MAX_WIDTH - 3;
                    i++) {
                char c = line.charAt(i);
                out.append(c);
                if ((c == '&' || c == '\u00a7') && i + 1 < line.length()
                        && isCodeChar(line.charAt(i + 1))) {
                    out.append(line.charAt(++i));
                } else {
                    visible++;
                }
            }
            return out.toString() + "...";
        }

        private static String commas(long value) {
            return String.format(java.util.Locale.US, "%,d", value);
        }

        /** Exact short decimal: 6.0 -> "6", 3.4 -> "3.4", 0.28 -> "0.28". */
        public static String decimal(double value) {
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                return "0";
            }
            double rounded = Math.round(value * 10000.0) / 10000.0;
            if (rounded == Math.rint(rounded)
                    && Math.abs(rounded) < 1.0e15) {
                return commas((long) rounded);
            }
            String s = String.format(java.util.Locale.US, "%.4f", rounded);
            while (s.endsWith("0")) s = s.substring(0, s.length() - 1);
            if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
            return s;
        }

        /**
         * Plain-words duration from minutes: "20 hours",
         * "1 hour 30 minutes", "45 minutes", "2 days 3 hours".
         * The two largest units only, so it always fits a card line.
         */
        public static String durationWords(long minutes) {
            long m = Math.max(0L, minutes);
            long days = m / 1440L;
            long hours = (m % 1440L) / 60L;
            long mins = m % 60L;
            if (days > 0) {
                return days + (days == 1 ? " day" : " days")
                        + (hours > 0 ? " " + hours
                                + (hours == 1 ? " hour" : " hours") : "");
            }
            if (hours > 0) {
                return hours + (hours == 1 ? " hour" : " hours")
                        + (mins > 0 ? " " + mins
                                + (mins == 1 ? " minute" : " minutes") : "");
            }
            return mins + (mins == 1 ? " minute" : " minutes");
        }

        /** Remaining-time words, rounded up so it never reads zero. */
        public static String remainingWords(long ms) {
            long minutes = (Math.max(0L, ms) + 59999L) / 60000L;
            return durationWords(minutes);
        }

        /** Toggle status + click line, one line, both platforms. */
        public static String toggleLine(boolean on) {
            return on ? "&a\u2714 ON &7\u00b7 &e\u25b6 Click to turn off"
                    : "&c\u2716 OFF &7\u00b7 &e\u25b6 Click to turn on";
        }

        /**
         * Append a footer idempotently: any existing copy of the
         * footer (and the blank before it) is stripped anywhere
         * first, so rebuilding lore 10 times gives identical lore
         * and duplicated footers clean up.
         */
        public static String[] withFooter(String[] lines, String footer) {
            List<String> out = new ArrayList<String>();
            if (lines != null) {
                for (String line : lines) {
                    if (line != null && !stripCodes(line).trim()
                            .equals(stripCodes(footer).trim())) {
                        out.add(line);
                    }
                }
            }
            while (!out.isEmpty()
                    && stripCodes(out.get(out.size() - 1)).trim().isEmpty()) {
                out.remove(out.size() - 1);
            }
            out.add("");
            out.add(footer);
            return out.toArray(new String[0]);
        }

        // ---- Boss GUI ----

        public static String bossSummonTitle(boolean warden) {
            return warden ? "&5&lSummon Lotus Warden"
                    : "&8&lSummon Lotus Wither";
        }

        /**
         * Header lore. pool is the difficulty-scaled pool actually
         * paid; keyAvailable is false when no crate module can mint
         * the key, so the card never promises a key that cannot drop.
         */
        public static String[] bossHeader(long pool, boolean keyAvailable,
                                          boolean keyEach,
                                          long cooldownMinutes) {
            String poolLine = "&7Reward pool: &6+" + commas(pool) + " Coins";
            if (visibleLength(poolLine) > MAX_WIDTH) {
                poolLine = "&7Pool: &6+" + commas(pool) + " Coins";
            }
            String keyLine = !keyAvailable
                    ? "&7Key: &cNone, Coins only"
                    : keyEach ? "&7Each fighter: &dCommon Crate Key"
                            : "&7Top fighter: &dCommon Crate Key";
            return new String[]{poolLine, keyLine,
                    "&7Cooldown: &f" + durationWords(cooldownMinutes)};
        }

        /** Summon card: health, split rule, click, category footer. */
        public static String[] bossSummon(double healthBase,
                                          double healthPerExtra) {
            List<String> lines = new ArrayList<String>();
            lines.add(fitLine("&7Health: &c" + decimal(healthBase)));
            if (healthPerExtra > 0) {
                lines.add(fitLine("&7Extra player: &c+"
                        + decimal(healthPerExtra) + " health"));
            }
            lines.add("&7Reward split by damage");
            lines.add("&e\u25b6 Click to summon here");
            return withFooter(lines.toArray(new String[0]), BOSS_FOOTER);
        }

        public static String bossClockTitle(boolean active) {
            return active ? "&c&lBoss active now" : "&a&lNo boss active";
        }

        /** Status clock: active note, then personal cooldown state. */
        public static String[] bossClock(boolean active,
                                         long cooldownLeftMs,
                                         boolean opBypass) {
            List<String> lines = new ArrayList<String>();
            if (active) lines.add("&7Summoning is paused.");
            if (cooldownLeftMs > 0 && opBypass) {
                lines.add("&7Operators skip cooldown.");
            } else if (cooldownLeftMs > 0) {
                lines.add("&7Cooldown: &f" + remainingWords(cooldownLeftMs));
            } else {
                lines.add("&7Cooldown: &aReady");
            }
            return lines.toArray(new String[0]);
        }

        /**
         * Legend: the rules the header and summon cards do not
         * already state. levelXp is the difficulty-scaled amount
         * each qualified fighter earns (0 = none).
         */
        public static String[] bossLegend(double minDamagePercent,
                                          long levelXp) {
            List<String> lines = new ArrayList<String>();
            if (minDamagePercent > 0) {
                String under = "&7Under " + decimal(minDamagePercent)
                        + "% of damage: no reward";
                if (visibleLength(under) > MAX_WIDTH) {
                    lines.add(fitLine("&7Under "
                            + decimal(minDamagePercent)
                            + "% of damage:"));
                    lines.add("&7No reward below that.");
                } else {
                    lines.add(under);
                }
            } else {
                lines.add("&7Any damage earns a share.");
            }
            lines.add("&7One boss at a time.");
            lines.add("&7Fades after 30 minutes,");
            lines.add("&7with no reward.");
            lines.add(levelXp > 0
                    ? fitLine("&7Level XP: &b+" + commas(levelXp))
                    : "&7Level XP: &cNone");
            lines.add("&7Coin Boost adds on top.");
            return lines.toArray(new String[0]);
        }

        // ---- Lobby wizard: frame and headers ----

        public static String[] lobbyLegend() {
            return new String[]{
                    "&7Change a setting, see it live.",
                    "&7Generate asks before building."};
        }

        public static String[] lobbyHeaderMain(boolean spawnSet) {
            return new String[]{
                    spawnSet ? "&7Lobby spawn is set."
                            : "&cLobby spawn is not set yet.",
                    "&7Changes save and apply live."};
        }

        public static String[] lobbyHeaderProtection(double radius) {
            return new String[]{
                    "&7ON means blocked near spawn.",
                    fitLine("&7Within &f" + decimal(radius)
                            + " &7blocks of spawn.")};
        }

        public static String[] lobbyHeaderPositions(boolean spawnSet) {
            return new String[]{
                    spawnSet ? "&7Spawn is set." : "&cSpawn is not set.",
                    "&7Spots save and apply live."};
        }

        public static String[] lobbyHeaderMaterials(String rolePretty,
                                                    String materialPretty) {
            return new String[]{
                    fit("&7Editing part: &f", rolePretty),
                    fit("&7Now: &f", materialPretty),
                    "&7Picking makes a custom palette."};
        }

        public static String[] lobbyHeaderHologram() {
            return new String[]{
                    "&7Text floating above the spawn.",
                    "&7Lines below are edited in chat."};
        }

        /** Confirm header; overCap warns with the exact block counts. */
        public static String[] lobbyHeaderConfirm(long blockCount,
                                                  long maxBlocks) {
            if (blockCount > maxBlocks) {
                String counts = "&7Blocks: &f" + commas(blockCount)
                        + " &7of &f" + commas(maxBlocks);
                if (visibleLength(counts) > MAX_WIDTH) {
                    counts = "&f" + commas(blockCount) + " &7of &f"
                            + commas(maxBlocks);
                }
                return new String[]{"&cToo many blocks to build.", counts};
            }
            return new String[]{
                    "&7Replaces blocks at your feet.",
                    "&7The region is backed up first."};
        }

        // ---- Lobby wizard: main page ----

        public static String titleTemplate(String templatePretty) {
            return fit("&e&lTemplate: &f", templatePretty);
        }

        public static String[] templateCard() {
            return new String[]{
                    "&7Void Island, Flat, Platform",
                    "&7or None.",
                    "&e\u25b6 Left next, right previous"};
        }

        public static String titleSize(int size) {
            return "&e&lSize: &f" + size + " blocks";
        }

        public static String[] sizeCard(long blockCount) {
            String blocks = "&7Blocks to build: &f" + commas(blockCount);
            if (visibleLength(blocks) > MAX_WIDTH) {
                blocks = "&7Blocks: &f" + commas(blockCount);
            }
            return new String[]{
                    "&7Radius from the centre.",
                    blocks,
                    "&e\u25b6 Left -1, right +1, shift 5"};
        }

        public static String titleDepth(int depth) {
            return "&e&lDepth: &f" + depth + (depth == 1 ? " layer" : " layers");
        }

        public static String[] depthCard() {
            return new String[]{
                    "&7Floor top, plus layers below.",
                    "&e\u25b6 Left -1, right +1, shift 5"};
        }

        public static String titlePalette(String palettePretty) {
            return fit("&e&lPalette: &f", palettePretty);
        }

        public static String[] paletteCard(String surfacePretty,
                                           String trimPretty) {
            return new String[]{
                    fit("&7Surface: &f", surfacePretty),
                    fit("&7Trim: &f", trimPretty),
                    "&e\u25b6 Left next, right previous"};
        }

        public static String[] materialsCard() {
            return new String[]{
                    "&7Pick a block for each part.",
                    "&e\u25b6 Click to open"};
        }

        public static String[] protectionCard(double radius) {
            return new String[]{
                    "&7Breaking, placing, fighting.",
                    fitLine("&7Radius: &f" + decimal(radius) + " blocks"),
                    "&e\u25b6 Click to open"};
        }

        public static String[] positionsCard() {
            return new String[]{
                    "&7Spawn and character spots.",
                    "&e\u25b6 Click to open"};
        }

        public static String[] joinSpawnCard(boolean on) {
            return new String[]{
                    "&7Players spawn here on join.",
                    toggleLine(on)};
        }

        public static String titleHologram(boolean on) {
            return "&e&lFloating text: " + (on ? "&aON" : "&cOFF");
        }

        public static String[] hologramCard(int lineCount) {
            return new String[]{
                    "&7Text floating above spawn.",
                    "&7Lines: &f" + lineCount,
                    "&e\u25b6 Click: edit \u00b7 Right: on/off"};
        }

        public static String[] particlesCard(boolean on,
                                             String typePretty) {
            String effect = "&7" + typePretty + " ring around spawn.";
            if (typePretty == null || typePretty.isEmpty()
                    || visibleLength(effect) > MAX_WIDTH) {
                effect = "&7Particle ring around spawn.";
            }
            return new String[]{effect, toggleLine(on)};
        }

        public static String[] generateCard(String templatePretty,
                                            long blockCount) {
            String blocks = "&7Blocks: &f" + commas(blockCount);
            return new String[]{
                    fit("&7Template: &f", templatePretty),
                    blocks,
                    "&7Builds here, sets spawn.",
                    "&7Backup first. Undo restores.",
                    "&e\u25b6 Click to review"};
        }

        public static String[] backupCard() {
            return new String[]{
                    "&7Save a copy, air included.",
                    "&e\u25b6 Click to back up"};
        }

        public static String[] undoCard(boolean hasBackup) {
            return new String[]{
                    hasBackup ? "&7Latest backup is ready."
                            : "&7No backup yet.",
                    "&7Undoing again redoes it.",
                    "&e\u25b6 Click to undo"};
        }

        public static String[] exportCard() {
            return new String[]{
                    "&7Saves the lobby to a file.",
                    "&7Import later by command:",
                    "&f/lotus lobby import <name>",
                    "&e\u25b6 Click to export"};
        }

        public static String[] infoCard() {
            return new String[]{
                    "&7Print lobby details in chat.",
                    "&e\u25b6 Click to print"};
        }

        public static String[] goToLobbyCard() {
            return new String[]{
                    "&7Teleport to the lobby spawn.",
                    "&e\u25b6 Click to teleport there"};
        }

        // ---- Lobby wizard: protection page ----

        public static String protectionTitle(String key) {
            if ("pvp".equals(key)) return "&e&lPlayer Fighting";
            return "&e&l" + pretty(key);
        }

        /** One plain-words line: what ON stops, per protection key. */
        public static String protectionEffect(String key) {
            if ("break".equals(key)) return "&7Stops block breaking.";
            if ("place".equals(key)) return "&7Stops block placing.";
            if ("pvp".equals(key)) return "&7Stops player fighting.";
            if ("hunger".equals(key)) return "&7Stops hunger loss.";
            if ("interact".equals(key)) {
                return "&7Stops doors, chests, buttons.";
            }
            if ("bucket".equals(key)) return "&7Stops bucket use.";
            if ("mob-damage".equals(key)) return "&7Stops mob fighting.";
            if ("fall-damage".equals(key)) return "&7Stops fall damage.";
            if ("environment-damage".equals(key)) {
                return "&7Stops fire, drowning, more.";
            }
            if ("explosions".equals(key)) {
                return "&7Stops explosion damage.";
            }
            if ("pistons".equals(key)) return "&7Stops pistons pushing.";
            if ("fluid".equals(key)) return "&7Stops water and lava flow.";
            if ("fire".equals(key)) return "&7Stops fire and burning.";
            if ("mob-spawn".equals(key)) return "&7Stops mobs spawning.";
            if ("item-drop".equals(key)) return "&7Stops dropping items.";
            if ("item-pickup".equals(key)) {
                return "&7Stops picking up items.";
            }
            return fit("&7Stops ", pretty(key).toLowerCase(
                    java.util.Locale.ROOT) + ".");
        }

        public static String[] protectionToggle(String key, boolean on) {
            return new String[]{protectionEffect(key), toggleLine(on)};
        }

        // ---- Lobby wizard: positions page ----

        public static String[] setSpawnCard() {
            return new String[]{
                    "&7Spawn becomes where you stand.",
                    "&e\u25b6 Click to set"};
        }

        public static String[] ringCard(int characterCount, double radius) {
            return new String[]{
                    "&7One of each at the spawn.",
                    fitLine("&7Characters: &f" + characterCount
                            + " &7\u00b7 Radius: &f" + decimal(radius)),
                    "&e\u25b6 Click to place ring"};
        }

        public static String titleCharacter(String typePretty) {
            return fit("&e&lCharacter: &f", typePretty);
        }

        public static String[] characterCard(boolean placed) {
            return new String[]{
                    placed ? "&a\u2714 Placed" : "&c\u2716 Not placed",
                    "&e\u25b6 Left-click: set here",
                    "&e\u25b6 Right-click: remove"};
        }

        // ---- Lobby wizard: materials page ----

        public static String titleRole(String rolePretty, boolean selected) {
            return fit((selected ? "&a&l" : "&e&l"), rolePretty);
        }

        public static String[] roleCard(String materialPretty) {
            return new String[]{
                    fit("&7Now: &f", materialPretty),
                    "&e\u25b6 Click to pick part"};
        }

        public static String titleMaterial(String materialPretty) {
            return fit("&f", materialPretty);
        }

        public static String[] materialCard(String rolePretty) {
            return new String[]{
                    fit("&7Use for the ", rolePretty + " part."),
                    "&e\u25b6 Click to set"};
        }

        // ---- Lobby wizard: hologram page ----

        public static String[] hologramToggleCard(boolean on) {
            return new String[]{
                    "&7Text floating above spawn.",
                    toggleLine(on)};
        }

        public static String titleHeight(double offsetY) {
            return fitLine("&e&lText height: &f" + decimal(offsetY));
        }

        public static String[] heightCard() {
            return new String[]{
                    "&7Blocks above the spawn.",
                    "&e\u25b6 Left -0.1, right +0.1",
                    "&e\u25b6 Shift for 0.5 steps"};
        }

        public static String titleSpacing(double spacing) {
            return fitLine("&e&lLine spacing: &f" + decimal(spacing));
        }

        public static String[] spacingCard() {
            return new String[]{
                    "&7Gap between text lines.",
                    "&e\u25b6 Left -0.02, right +0.02",
                    "&e\u25b6 Shift for 0.1 steps"};
        }

        public static String[] addLineCard(int maxLines) {
            return new String[]{
                    "&7Type the new line in chat.",
                    "&7Up to &f" + maxLines + " &7lines.",
                    "&e\u25b6 Click to add"};
        }

        public static String[] respawnTextCard() {
            return new String[]{
                    "&7Rebuild text at the spawn.",
                    "&e\u25b6 Click to respawn"};
        }

        /** Hologram line preview: codes stripped, fits one card line. */
        public static String previewLine(String raw) {
            String plain = stripCodes(raw).trim();
            if (plain.length() > MAX_WIDTH) {
                plain = plain.substring(0, MAX_WIDTH - 3) + "...";
            }
            return "&f" + plain;
        }

        public static String[] lineCard(String rawLine) {
            return new String[]{
                    previewLine(rawLine),
                    "&e\u25b6 Left-click: edit in chat",
                    "&e\u25b6 Right-click: remove line"};
        }

        // ---- Lobby wizard: confirm page ----

        /**
         * Generate confirm card. spawnMoves is true on Paper, where
         * generating also moves the lobby spawn to the centre; the
         * mod builds at the existing spawn, so its line says so.
         */
        public static String[] confirmGenerateCard(String templatePretty,
                int size, int depth, String palettePretty,
                long blockCount, boolean spawnMoves) {
            return new String[]{
                    fit("&7Template: &f", templatePretty),
                    "&7Size: &f" + size + " &7Depth: &f" + depth,
                    fit("&7Palette: &f", palettePretty),
                    "&7Blocks: &f" + commas(blockCount),
                    "&7Backup first, then build here.",
                    spawnMoves ? "&7Spawn moves to the centre."
                            : "&7Builds at the lobby spawn.",
                    "&e\u25b6 Click to generate"};
        }
    }
}
