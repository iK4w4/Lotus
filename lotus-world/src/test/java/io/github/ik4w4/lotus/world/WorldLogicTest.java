package io.github.ik4w4.lotus.world;

import java.util.Arrays;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/** Pure-logic checks, main harness, no JUnit. Exit 1 on any failure. */
public final class WorldLogicTest {
    private static int passed = 0, failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) passed++;
        else { failed++; System.out.println("FAIL: " + name); }
    }

    public static void main(String[] args) {
        // Lobby pretty names/hints: raw ids read as words.
        check("pretty void-island",
                "Void Island".equals(LobbyGui.pretty("void-island")));
        check("pretty END_STONE",
                "End Stone".equals(LobbyGui.pretty("END_STONE")));
        check("pretty mob-damage",
                "Mob Damage".equals(LobbyGui.pretty("mob-damage")));
        check("pretty null", "".equals(LobbyGui.pretty(null)));
        // Claims: area/cost/refund math shown
        WorldMath.ClaimBox box = new WorldMath.ClaimBox(0, 0, 15, 15);
        check("16x16 width", box.width() == 16 && box.depth() == 16);
        check("16x16 area 256", box.area() == 256);
        check("cost 1/block = 256", WorldMath.claimCost(box, 1) == 256);
        check("refund 50% = 128", WorldMath.claimRefund(256, 50) == 128);
        check("64x64 area 4096", new WorldMath.ClaimBox(0, 0, 63, 63).area() == 4096);
        check("reversed corners", new WorldMath.ClaimBox(15, 15, 0, 0).area() == 256);
        check("contains inside", box.contains(0, 0) && box.contains(15, 15));
        check("contains outside", !box.contains(16, 0) && !box.contains(0, -1));
        check("validate ok", WorldMath.validateClaim(box, 8, 64) == null);
        check("validate too small",
                "too-small".equals(WorldMath.validateClaim(
                        new WorldMath.ClaimBox(0, 0, 6, 20), 8, 64)));
        check("validate too big",
                "too-big".equals(WorldMath.validateClaim(
                        new WorldMath.ClaimBox(0, 0, 64, 20), 8, 64)));
        check("overlap true", box.overlaps(new WorldMath.ClaimBox(15, 15, 30, 30)));
        check("overlap edge false",
                !box.overlaps(new WorldMath.ClaimBox(16, 0, 30, 15)));
        check("buffer inside", box.withinBuffer(31, 0, 16));
        check("buffer outside", !box.withinBuffer(32, 0, 16));
        check("refund floor", WorldMath.claimRefund(255, 50) == 127);
        // Claim box straddling lobby circle, corners outside it.
        check("claim circle straddle",
                new WorldMath.ClaimBox(-40, -8, 40, 8)
                        .intersectsCircleXZ(0.5, 0.5, 32));
        check("claim circle clear",
                !new WorldMath.ClaimBox(40, 40, 55, 55)
                        .intersectsCircleXZ(0.5, 0.5, 32));
        check("loc NaN rejected",
                WorldStore.Loc.decode("world|NaN|64|0|0|0") == null);
        check("loc inf rejected",
                WorldStore.Loc.decode("world|0|64|Infinity|0|0") == null);
        check("writer quote newline flattened",
                LobbyConfigWriter.quote("a\nb").indexOf('\n') < 0);
        String dupYaml = LobbyConfigWriter.setScalar(
                "lobby:\n  size: 1\n  size: 2\n",
                new String[]{"lobby", "size"}, "3");
        check("writer dup last wins",
                dupYaml.contains("size: 1") && dupYaml.contains("size: 3")
                        && !dupYaml.contains("size: 2"));

        // RTP bounds: 2000 samples all in annulus 1000..12000
        Random random = new Random(42);
        boolean allIn = true;
        for (int i = 0; i < 2000; i++) {
            int[] pt = WorldMath.rtpPoint(random, 0, 0, 1000, 12000);
            if (!WorldMath.rtpInBounds(pt[0], pt[1], 0, 0, 1000, 12000)) allIn = false;
        }
        check("rtp 2000 samples in bounds", allIn);
        int[] offset = WorldMath.rtpPoint(new Random(1), 500, -500, 1000, 12000);
        check("rtp offset center bounds",
                WorldMath.rtpInBounds(offset[0], offset[1], 500, -500, 1000, 12000));
        boolean attemptIn = true;
        Random ar = new Random(7);
        for (int a = 0; a < 12; a++) {
            int[] pt = WorldMath.rtpPointAttempt(ar, 0, 0, 1000, 12000, a);
            if (!WorldMath.rtpInBounds(pt[0], pt[1], 0, 0, 1000, 12000)) {
                attemptIn = false;
            }
        }
        check("rtp attempt points in bounds", attemptIn);
        check("rtp direction north", WorldMath.direction8(0, -5).equals("north"));
        check("rtp direction east", WorldMath.direction8(5, 0).equals("east"));
        check("rtp direction south-west",
                WorldMath.direction8(-5, 5).equals("south-west"));
        check("rtp direction north-east",
                WorldMath.direction8(5, -5).equals("north-east"));
        check("rtp distance m", WorldMath.formatDistance(850).equals("850m"));
        check("rtp distance km", WorldMath.formatDistance(8400).equals("8.4km"));
        check("rtp distance km whole",
                WorldMath.formatDistance(12000).equals("12km"));
        check("rtp biome pretty",
                WorldMath.prettyBiome("DEEP_DARK").equals("Deep Dark"));
        check("rtp biome namespaced",
                WorldMath.prettyBiome("minecraft:plains").equals("Plains"));
        check("rtp duration s", WorldMath.formatDuration(45).equals("45s"));
        check("rtp duration m", WorldMath.formatDuration(65).equals("1m 05s"));
        check("rtp progress bar",
                WorldMath.progressBar(40, 10).length() == 10
                        && WorldMath.progressBar(100, 10)
                                .indexOf('\u25a1') < 0);
        check("rtp unsafe leaves", WorldMath.unsafeRtpGround("OAK_LEAVES"));
        check("rtp unsafe powder snow",
                WorldMath.unsafeRtpGround("powder_snow"));
        check("rtp safe grass", !WorldMath.unsafeRtpGround("GRASS_BLOCK"));
        check("rtp slope ok",
                WorldMath.rtpSlopeOk(64, new int[]{62, 66, 64, 63}, 3));
        check("rtp slope cliff",
                !WorldMath.rtpSlopeOk(64, new int[]{64, 40, 64, 64}, 3));

        // Home limits
        check("home guest 1", WorldMath.homeLimit(
                new boolean[]{true, false, false}, new int[]{1, 2, 5}, 1) == 1);
        check("home friend 2", WorldMath.homeLimit(
                new boolean[]{true, true, false}, new int[]{1, 2, 5}, 1) == 2);
        check("home vip 5", WorldMath.homeLimit(
                new boolean[]{true, true, true}, new int[]{1, 2, 5}, 1) == 5);
        check("home fallback", WorldMath.homeLimit(
                new boolean[]{false}, new int[]{2}, 1) == 1);

        // Chat format
        String fmt = WorldMath.chatFormat("[{level}] {rank} {name}: {message}",
                8, "[OWNER]", "ExampleOwner");
        check("chat format", fmt.equals("[8] [OWNER] ExampleOwner: %2$s"));
        String pct = WorldMath.chatFormat("{name} 100% {message}", 1, "", "A%B");
        check("chat percent escaped", pct.equals("A%%B 100%% %2$s"));

        // Async chat snapshot: rendered purely from captured state.
        // Expected string built by hand: &6 -> section-6, &c&l[OWNER]
        // colourised once, {coins} from the map, {message} -> %2$s,
        // literal % in the name escaped for setFormat.
        Map<String, String> chatValues = new HashMap<String, String>();
        chatValues.put("level", "8");
        chatValues.put("rank", "\u00a7c\u00a7l[OWNER]");
        chatValues.put("name", "ExampleOwner");
        chatValues.put("coins", "1,234");
        WorldMath.ChatSnapshot snap = new WorldMath.ChatSnapshot(
                chatValues, 8, "&c&l[OWNER]", "ExampleOwner");
        String chatRendered = WorldMath.renderChatFormat(
                "&6[{level}] {rank} &f{name} &7({coins}): &f{message}",
                snap);
        check("chat snapshot render", chatRendered.equals(
                "\u00a76[8] \u00a7c\u00a7l[OWNER] \u00a7fExampleOwner "
                        + "\u00a77(1,234): \u00a7f%2$s"));
        // Snapshot is a copy: mutating the source map afterwards
        // (main thread moving on) must not change what the async
        // thread renders.
        chatValues.put("coins", "999");
        chatValues.put("name", "Changed");
        check("chat snapshot immutable copy",
                WorldMath.renderChatFormat("{name} {coins}", snap)
                        .equals("ExampleOwner 1,234"));
        boolean unmodifiable = false;
        try {
            snap.values.put("coins", "0");
        } catch (UnsupportedOperationException ex) {
            unmodifiable = true;
        }
        check("chat snapshot values unmodifiable", unmodifiable);
        check("chat snapshot null -> null format",
                WorldMath.renderChatFormat("{name}: {message}", null) == null);
        WorldMath.ChatSnapshot pctSnap = new WorldMath.ChatSnapshot(
                null, 1, null, "A%B");
        check("chat snapshot percent escaped",
                WorldMath.renderChatFormat("{name} 100% {message}", pctSnap)
                        .equals("A%%B 100%% %2$s"));
        check("chat snapshot unknown placeholder kept",
                WorldMath.renderChatFormat("{nope} {message}", pctSnap)
                        .equals("{nope} %2$s"));

        // Claim automation zones: owner UUID strings, null = wilderness
        String ownerA = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
        String ownerB = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";
        String unknown = WorldMath.ZONE_UNKNOWN;
        String conflict = WorldMath.ZONE_CONFLICT;
        // Hopper move/pickup: symmetric border rule
        check("auto move wild->wild allowed",
                !WorldMath.automationMoveBlocked(null, null));
        check("auto move wild->unknown allowed",
                !WorldMath.automationMoveBlocked(null, unknown));
        check("auto move unknown->wild allowed",
                !WorldMath.automationMoveBlocked(unknown, null));
        check("auto move same claim allowed",
                !WorldMath.automationMoveBlocked(ownerA, ownerA));
        check("auto move claim->wild blocked (drain)",
                WorldMath.automationMoveBlocked(ownerA, null));
        check("auto move wild->claim blocked (fill)",
                WorldMath.automationMoveBlocked(null, ownerA));
        check("auto move claim A->claim B blocked",
                WorldMath.automationMoveBlocked(ownerA, ownerB));
        check("auto move claim->unknown blocked",
                WorldMath.automationMoveBlocked(ownerA, unknown));
        check("auto move unknown->claim blocked",
                WorldMath.automationMoveBlocked(unknown, ownerA));
        check("auto move conflict->wild blocked",
                WorldMath.automationMoveBlocked(conflict, null));
        check("auto move conflict->owner blocked",
                WorldMath.automationMoveBlocked(conflict, ownerA));
        // Dispenser/dropper: destination-protecting only
        check("auto dispense wild->wild allowed",
                !WorldMath.automationDispenseBlocked(null, null));
        check("auto dispense claim->wild allowed (border output)",
                !WorldMath.automationDispenseBlocked(ownerA, null));
        check("auto dispense same claim allowed",
                !WorldMath.automationDispenseBlocked(ownerA, ownerA));
        check("auto dispense wild->claim blocked (fire in)",
                WorldMath.automationDispenseBlocked(null, ownerA));
        check("auto dispense claim A->claim B blocked",
                WorldMath.automationDispenseBlocked(ownerA, ownerB));
        // Double chest zone combining
        check("auto zone wild+wild",
                WorldMath.combineZones(null, null) == null);
        check("auto zone claimed half governs",
                ownerA.equals(WorldMath.combineZones(ownerA, null))
                        && ownerA.equals(
                                WorldMath.combineZones(null, ownerA)));
        check("auto zone same owner both halves",
                ownerA.equals(WorldMath.combineZones(ownerA, ownerA)));
        check("auto zone two owners conflict",
                conflict.equals(WorldMath.combineZones(ownerA, ownerB)));

        // Tab sort: owner weight100 -> lotus00, guest10 -> lotus90
        check("tab owner top", WorldMath.tabTeamName(100, 100).equals("lotus00"));
        check("tab guest below", WorldMath.tabTeamName(10, 100).equals("lotus90"));
        check("tab order", WorldMath.tabTeamName(100, 100)
                .compareTo(WorldMath.tabTeamName(10, 100)) < 0);

        // Nametag teams: ordinal 0 = owner sorts on top, then rank,
        // then higher level first inside one rank. Names stay inside
        // the classic 16-char team-name limit.
        String ownerTeam = WorldMath.nametagTeamName(0, 120, "p", "");
        String vipTeam = WorldMath.nametagTeamName(2, 120, "p", "");
        String guestTeam = WorldMath.nametagTeamName(5, 1, "p", "");
        check("nametag owner top", ownerTeam.compareTo(vipTeam) < 0
                && vipTeam.compareTo(guestTeam) < 0);
        check("nametag level desc in rank",
                WorldMath.nametagTeamName(2, 120, "p", "")
                        .compareTo(WorldMath.nametagTeamName(2, 3, "p", ""))
                        < 0);
        check("nametag team name <=16", ownerTeam.length() <= 16
                && ownerTeam.startsWith("lotus00"));
        check("nametag same text same team",
                WorldMath.nametagTeamName(2, 40, "abc", "x")
                        .equals(WorldMath.nametagTeamName(2, 40, "abc", "x")));
        check("nametag diff text diff team",
                !WorldMath.nametagTeamName(2, 40, "abc", "")
                        .equals(WorldMath.nametagTeamName(2, 40, "abd", "")));
        check("nametag clamps", WorldMath.nametagTeamName(-1, 5000, "", "")
                .startsWith("lotus00000"));

        // Nametag split at {name}: prefix is level+rank, suffix is
        // whatever follows the name. VIP = pink heart, by hand:
        // &b->section-b, &d&l->section-d section-l, &f->section-f.
        Map<String, String> tagValues = new HashMap<String, String>();
        tagValues.put("level", "42");
        tagValues.put("rank", "\u00a7d\u00a7l[VIP]");
        tagValues.put("name", "ExamplePlayer");
        String[] vipParts = WorldMath.nametagParts(
                "&b[{level}] {rank} &f{name}", tagValues);
        check("nametag vip prefix", vipParts[0].equals(
                "\u00a7b[42] \u00a7d\u00a7l[VIP] \u00a7f"));
        check("nametag vip suffix empty", vipParts[1].equals(""));
        String[] heartParts = WorldMath.nametagParts(
                "&b[{level}] {rank} &f{name} &d\u2764", tagValues);
        check("nametag suffix heart",
                heartParts[1].equals(" \u00a7d\u2764"));
        String[] playerParts = WorldMath.nametagParts(
                "{rank} {player}!", tagValues);
        check("nametag {player} split", playerParts[0].equals(
                "\u00a7d\u00a7l[VIP] ")
                && playerParts[1].equals("!"));
        String[] noName = WorldMath.nametagParts("&b[{level}]", tagValues);
        check("nametag no-name prefix", noName[0].equals("\u00a7b[42] ")
                && noName[1].equals(""));

        // Team text cap: 64 classic limit, never a dangling section
        // sign or half a hex sequence at the cut.
        StringBuilder longTag = new StringBuilder();
        for (int i = 0; i < 100; i++) longTag.append('x');
        String[] capped = WorldMath.nametagParts(
                longTag.toString() + "{name}", tagValues);
        check("nametag prefix capped 64", capped[0].length() == 64);
        String dangling = WorldMath.truncateLegacy(
                "abc\u00a7def", 4);
        check("truncate drops dangling section", dangling.equals("abc"));
        String hexCut = WorldMath.truncateLegacy(
                "ab" + WorldMath.colorize("&#FF0000") + "Red", 8);
        check("truncate drops half hex", hexCut.equals("ab"));
        check("truncate under cap unchanged",
                WorldMath.truncateLegacy("abc", 64).equals("abc"));

        // Rank resolution: permission or config assignment, highest
        // weight held wins, lowest rank is the fallback.
        String[] rankNames = {"owner", "admin", "vip", "friend",
                "member", "guest"};
        int[] rankWeights = {100, 80, 60, 50, 40, 10};
        boolean[] none = {false, false, false, false, false, false};
        check("rank fallback guest",
                WorldMath.pickRank(rankNames, rankWeights, none, null) == 5);
        check("rank assigned vip (ExamplePlayer)",
                WorldMath.pickRank(rankNames, rankWeights, none,
                        "vip") == 2);
        check("rank assigned case-insensitive",
                WorldMath.pickRank(rankNames, rankWeights, none,
                        "VIP") == 2);
        boolean[] friendPerm = {false, false, false, true, false, false};
        check("rank assignment beats lighter permission",
                WorldMath.pickRank(rankNames, rankWeights, friendPerm,
                        "vip") == 2);
        boolean[] ownerPerm = {true, false, false, false, false, false};
        check("rank assignment never demotes owner",
                WorldMath.pickRank(rankNames, rankWeights, ownerPerm,
                        "vip") == 0);
        check("rank unknown assignment falls back",
                WorldMath.pickRank(rankNames, rankWeights, none,
                        "nope") == 5);
        check("rank no ranks -1", WorldMath.pickRank(new String[0],
                new int[0], new boolean[0], "vip") == -1);

        // Assignment lookup: name or UUID, case-insensitive, UUID wins.
        Map<String, String> assignments = new HashMap<String, String>();
        assignments.put("exampleplayer", "vip");
        assignments.put("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa", "admin");
        check("assign by name", "vip".equals(WorldMath.assignedRank(
                assignments, "ExamplePlayer", "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb")));
        check("assign by uuid wins", "admin".equals(WorldMath.assignedRank(
                assignments, "ExamplePlayer",
                "AAAAAAAA-AAAA-AAAA-AAAA-AAAAAAAAAAAA")));
        check("assign none", WorldMath.assignedRank(
                assignments, "ExampleOwner", null) == null);
        check("assign empty map", WorldMath.assignedRank(
                null, "ExamplePlayer", null) == null);

        // Sidebar lines + unique blanks
        List<String> lines = WorldMath.sidebarLines(
                Arrays.asList("Purse {purse}", "", "Lv {level}", "",
                        "{players} online {ping}ms {world}"),
                "1,000", 8, 3, 42, "Lobby");
        check("sidebar purse", lines.get(0).equals("Purse 1,000"));
        check("sidebar level", lines.get(2).equals("Lv 8"));
        check("sidebar blanks unique", !lines.get(1).equals(lines.get(3)));
        check("sidebar tail", lines.get(4).equals("3 online 42ms Lobby"));

        // Daily streak
        check("daily same day blocked", WorldMath.nextStreak(100, 100, 3) == -1);
        check("daily yesterday +1", WorldMath.nextStreak(99, 100, 3) == 4);
        check("daily gap reset", WorldMath.nextStreak(90, 100, 3) == 1);
        List<Long> rewards = Arrays.asList(200L, 300L, 450L, 650L, 900L, 1300L, 2000L);
        check("daily day1 200", WorldMath.dailyReward(rewards, 1) == 200);
        check("daily day7 2000", WorldMath.dailyReward(rewards, 7) == 2000);
        check("daily day30 capped 2000", WorldMath.dailyReward(rewards, 30) == 2000);


        // Hex + & colours
        check("hex colour", WorldMath.colorize("&#FF0000Red")
                .equals("\u00a7x\u00a7f\u00a7f\u00a70\u00a70\u00a70\u00a70Red"));
        check("hex lowercase", WorldMath.colorize("&#a1b2c3x")
                .equals("\u00a7x\u00a7a\u00a71\u00a7b\u00a72\u00a7c\u00a73x"));
        check("amp colour", WorldMath.colorize("&a&lHi").equals("\u00a7a\u00a7lHi"));
        check("amp uppercase code", WorldMath.colorize("&A").equals("\u00a7a"));
        check("invalid hex untouched",
                WorldMath.colorize("&#GGGGGG").equals("&#GGGGGG"));
        check("short hex untouched", WorldMath.colorize("&#FFF").equals("&#FFF"));
        check("invalid code untouched", WorldMath.colorize("&z").equals("&z"));
        check("trailing amp untouched", WorldMath.colorize("a&").equals("a&"));
        check("colorize null", WorldMath.colorize(null).equals(""));
        check("isHexColor", WorldMath.isHexColor("FF00aa")
                && !WorldMath.isHexColor("FF00a") && !WorldMath.isHexColor(null));

        // Placeholder rendering
        Map<String, String> values = new HashMap<String, String>();
        values.put("player", "ExampleOwner"); values.put("level", "8");
        values.put("rank", "[OWNER]"); values.put("coins", "1,000");
        values.put("online", "3"); values.put("ping", "42");
        values.put("world", "Lobby");
        check("placeholder line", WorldMath.renderPlaceholders(
                "{player} Lv{level} {rank} {coins} {online} {ping}ms {world}",
                values).equals("ExampleOwner Lv8 [OWNER] 1,000 3 42ms Lobby"));
        check("placeholder unknown kept", WorldMath.renderPlaceholders(
                "{nope} {player}", values).equals("{nope} ExampleOwner"));
        check("placeholder no recursion", WorldMath.renderPlaceholders(
                "{player}", java.util.Collections.singletonMap(
                        "player", "{level}")).equals("{level}"));
        check("placeholder unclosed kept", WorldMath.renderPlaceholders(
                "{player", values).equals("{player"));
        check("placeholder null template",
                WorldMath.renderPlaceholders(null, values).equals(""));

        // Sidebar render: placeholders, unique blanks AND duplicates
        List<String> rendered = WorldMath.renderLines(
                Arrays.asList("{player}", "", "same", "same", ""),
                values);
        check("sidebar render player", rendered.get(0).equals("ExampleOwner"));
        check("sidebar dup unique", !rendered.get(2).equals(rendered.get(3)));
        check("sidebar blanks unique 2",
                !rendered.get(1).equals(rendered.get(4)));
        check("sidebar legacy aliases", WorldMath.sidebarLines(
                Arrays.asList("{coins} {online}"), "5", 1, 2, 3, "w")
                .get(0).equals("5 2"));
        // Blanks are invisible &r runs, not trimmable spaces
        check("sidebar blank is &r", rendered.get(1).equals("&r"));
        check("sidebar blank 2 is &r&r", rendered.get(4).equals("&r&r"));

        // Sidebar design (remake 2026-12-31 Candidate B, shared
        // template): 12 lines, blank-line rhythm, no separator
        // glyph, objective is the live line itself, plain yellow
        // footer; purse exact comma under 100M, floored compact
        // at/above.
        List<String> sb = WorldMath.sidebarTemplate();
        check("sidebar template 12 lines", sb.size() == 12);
        check("sidebar date+time first",
                sb.get(0).equals("&7{date} &8\u00b7 &7{time}"));
        check("sidebar location marker",
                sb.get(1).contains("\u23e3") && sb.get(1).contains("{world}"));
        check("sidebar blanks at 2/6/8/10",
                sb.get(2).isEmpty() && sb.get(6).isEmpty()
                        && sb.get(8).isEmpty() && sb.get(10).isEmpty());
        boolean noSeparator = true;
        for (String sbLine : sb) {
            if (sbLine.indexOf('\u2501') >= 0) noSeparator = false;
        }
        check("sidebar no separator glyph", noSeparator);
        check("sidebar level no brackets",
                sb.get(4).equals("&7Level: &6&l{level}"));
        check("sidebar players+ping merged",
                sb.get(7).equals("&7Players: &a{online} &8\u00b7 "
                        + "&7Ping: {ping_colored} &7ms"));
        check("sidebar objective line",
                sb.get(9).equals("{objective}"));
        check("sidebar footer plain yellow",
                sb.get(11).equals("&e/lotus menu"));
        check("sidebar purse exact small",
                WorldMath.sidebarPurse(360034L).equals("360,034"));
        check("sidebar purse exact 9.4M",
                WorldMath.sidebarPurse(9412345L).equals("9,412,345"));
        check("sidebar purse exact under 100M",
                WorldMath.sidebarPurse(99999999L).equals("99,999,999"));
        check("sidebar purse compact 100M",
                WorldMath.sidebarPurse(100000000L).equals("100M"));
        check("sidebar purse compact floored",
                WorldMath.sidebarPurse(4999997304129L).equals("4.99T"));
        check("sidebar purse cap",
                WorldMath.sidebarPurse(100000000000000L).equals("100T"));
        check("sidebar purse zero",
                WorldMath.sidebarPurse(0L).equals("0"));
        check("ping green", WorldMath.pingColored(40).equals("&a40"));
        check("ping yellow", WorldMath.pingColored(104).equals("&e104"));
        check("ping gold", WorldMath.pingColored(200).equals("&6200"));
        check("ping red", WorldMath.pingColored(400).equals("&c400"));
        check("world name overworld",
                WorldMath.worldDisplayName("world").equals("Overworld"));
        check("world name nether",
                WorldMath.worldDisplayName("minecraft:the_nether")
                        .equals("Nether"));
        check("world name end",
                WorldMath.worldDisplayName("world_the_end")
                        .equals("The End"));
        check("world name custom",
                WorldMath.worldDisplayName("my_world").equals("my world"));
        // Fixed entry keys: 15 unique invisible keys, stable teams.
        java.util.Set<String> sbKeys = new java.util.HashSet<String>();
        for (int i = 0; i < 15; i++) {
            sbKeys.add(WorldMath.sidebarEntryKey(i));
            check("sidebar team name " + i,
                    WorldMath.sidebarTeamName(i)
                            .equals("lotus_sb_" + i));
        }
        check("sidebar entry keys unique", sbKeys.size() == 15);
        // Rendered worst case stays within classic 64-char prefix.
        Map<String, String> sbValues = new HashMap<String, String>();
        sbValues.put("date", "31 Dec 2026");
        sbValues.put("time", "02:19");
        sbValues.put("world", "Overworld");
        sbValues.put("coins_sidebar", WorldMath.sidebarPurse(99999999L));
        sbValues.put("level", "120");
        sbValues.put("rank", "&c&l[OWNER]");
        sbValues.put("online", "20");
        sbValues.put("ping_colored", WorldMath.pingColored(104));
        sbValues.put("daily", "&7Claimed &8\u00b7 &fstreak 30");
        sbValues.put("objective",
                "&7\u2726 Daily claimed &8\u00b7 &fstreak 30");
        for (String line : WorldMath.renderLines(sb, sbValues)) {
            check("sidebar line classic cap " + line,
                    WorldMath.colorize(line).length() <= 64);
        }

        // Final entries: unique after colourise/truncate, blanks invisible
        List<String> entries = WorldMath.uniqueEntries(Arrays.asList(
                " ", "  ", "\u00a7r", "same", "same", "", "same"));
        check("entries all unique",
                new java.util.HashSet<String>(entries).size() == entries.size());
        check("entries blank 1", entries.get(0).equals("\u00a7r"));
        check("entries blank 2", entries.get(1).equals("\u00a7r\u00a7r"));
        check("entries first same kept", entries.get(3).equals("same"));
        check("entries dup suffixed",
                entries.get(4).equals("same\u00a7r"));
        String longLine = "0123456789012345678901234567890123456789"
                + "012345678901234567890123456789";
        List<String> longEntries = WorldMath.uniqueEntries(
                Arrays.asList(longLine, longLine, longLine));
        check("entries long dups unique",
                new java.util.HashSet<String>(longEntries).size() == 3);

        // Config validation pure helpers
        check("int valid", WorldMath.intInRange(5, 1, 10, 3) == 5);
        check("int too big default", WorldMath.intInRange(99, 1, 10, 3) == 3);
        check("int string default", WorldMath.intInRange("5", 1, 10, 3) == 3);
        check("int null default", WorldMath.intInRange(null, 1, 10, 3) == 3);
        check("long valid", WorldMath.longInRange(12000L, 16, 30000000, 1) == 12000L);
        check("double NaN default",
                WorldMath.doubleInRange(Double.NaN, 0, 10, 1.0) == 1.0);
        check("double inf default", WorldMath.doubleInRange(
                Double.POSITIVE_INFINITY, 0, 10, 1.0) == 1.0);
        check("bool valid", WorldMath.boolValue(Boolean.FALSE, true) == false);
        check("bool string default", WorldMath.boolValue("yes", true) == true);
        check("string valid", WorldMath.stringValue("x", "d").equals("x"));
        check("string number default", WorldMath.stringValue(5, "d").equals("d"));
        check("invalid number detect", WorldMath.isInvalidNumber("x", 0, 10)
                && WorldMath.isInvalidNumber(99, 0, 10)
                && !WorldMath.isInvalidNumber(5, 0, 10)
                && !WorldMath.isInvalidNumber(null, 0, 10));

        // Claim buffer / cost / refund edges
        check("buffer overlap", box.overlapsBuffered(
                new WorldMath.ClaimBox(20, 0, 30, 15), 5));
        check("buffer no overlap", !box.overlapsBuffered(
                new WorldMath.ClaimBox(22, 0, 30, 15), 5));
        check("buffer zero = overlap", !box.overlapsBuffered(
                new WorldMath.ClaimBox(16, 0, 30, 15), 0));
        check("refund clamp 100", WorldMath.claimRefund(256, 250) == 256);
        check("refund negative percent", WorldMath.claimRefund(256, -5) == 0);
        check("cost zero per block", WorldMath.claimCost(box, 0) == 0);
        check("cost overflow capped", WorldMath.claimCost(
                new WorldMath.ClaimBox(0, 0, 100000, 100000),
                Long.MAX_VALUE) == Long.MAX_VALUE);

        // Daily rewards table
        Map<Integer, Long> table = new HashMap<Integer, Long>();
        table.put(14, 3000L); table.put(30, 7500L);
        check("daily table before", WorldMath.dailyRewardTable(
                table, rewards, 7) == 2000);
        check("daily table exact", WorldMath.dailyRewardTable(
                table, rewards, 14) == 3000);
        check("daily table between", WorldMath.dailyRewardTable(
                table, rewards, 20) == 3000);
        check("daily table after", WorldMath.dailyRewardTable(
                table, rewards, 90) == 7500);
        check("daily empty rewards", WorldMath.dailyReward(
                java.util.Collections.<Long>emptyList(), 3) == 0);

        // Cooldowns + home names
        check("cooldown remaining", WorldMath.cooldownRemaining(
                1000, 4000, 60000) == 57000);
        check("cooldown ready", WorldMath.cooldownRemaining(
                1000, 999999, 60000) == 0);
        check("cooldown seconds ceil", WorldMath.cooldownSeconds(57001) == 58);
        check("home name ok", WorldMath.validHomeName("base-1_a", 16));
        check("home name space bad", !WorldMath.validHomeName("my base", 16));
        check("home name too long", !WorldMath.validHomeName("abcdefghijklmnopq", 16));
        check("home limit negative fallback", WorldMath.homeLimit(
                new boolean[]{false}, new int[]{2}, -1) == 0);

        // Difficulty scaling (base tables are normal preset). Scaled
        // totals are Difficulty.scale outputs (claimCost x1.5 hard,
        // x0.5 super-easy, coins x2 super-easy); downstream exact.
        // Claim: scale the TOTAL 256 -> 384 hard / 128 super-easy,
        // never the 1/block price (rounding would lose it).
        check("claim 16x16 hard total 384",
                WorldMath.claimCost(box, 1) * 3 / 2 == 384);
        check("claim 16x16 super-easy total 128",
                WorldMath.claimCost(box, 1) / 2 == 128);
        check("claim 64x64 hard total 6144",
                WorldMath.claimCost(new WorldMath.ClaimBox(0, 0, 63, 63), 1)
                        * 3 / 2 == 6144);
        // Refund = % of stored paid cost: bought on hard at 384, refund
        // 192 even if the preset is back to normal (never 50% of 256).
        check("refund of scaled paid 384 = 192",
                WorldMath.claimRefund(384, 50) == 192);
        check("refund of scaled paid 6144 = 3072",
                WorldMath.claimRefund(6144, 50) == 3072);
        check("refund normal paid unchanged",
                WorldMath.claimRefund(256, 50) == 128);
        // Daily x2: day1 200->400, day7 2000->4000, table day14 3000->6000.
        check("daily day1 super-easy 400",
                WorldMath.dailyReward(rewards, 1) * 2 == 400);
        check("daily day7 super-easy 4000",
                WorldMath.dailyReward(rewards, 7) * 2 == 4000);
        check("daily table day14 super-easy 6000",
                WorldMath.dailyRewardTable(table, rewards, 14) * 2 == 6000);

        // Screenshot bugs 2026-12-29: dynamic welcome + commands
        // admin filtering.
        check("welcome key lobby set",
                "lobby.welcome".equals(WorldMath.welcomeMessageKey(true)));
        check("welcome key lobby unset",
                "lobby.welcome-no-lobby".equals(
                        WorldMath.welcomeMessageKey(false)));
        check("welcome subtitle lobby set",
                "NPC text".equals(WorldMath.welcomeSubtitle(
                        true, "NPC text", "menu text")));
        check("welcome subtitle lobby unset",
                "menu text".equals(WorldMath.welcomeSubtitle(
                        false, "NPC text", "menu text")));
        check("welcome subtitle null safe",
                "".equals(WorldMath.welcomeSubtitle(false, "x", null)));
        List<String> playerCmds = Arrays.asList(
                "&eWorld &7/lotus lobby /lotus rtp",
                "&eInfo &7/lotus rules /lotus commands");
        List<String> adminCmds = Arrays.asList(
                "&cAdmin &7/lotus world <setlobby|reload>",
                "&cAdmin &7/lotus broadcast <message>");
        check("commands player no admin lines",
                WorldMath.commandsLines(playerCmds, adminCmds, false)
                        .equals(playerCmds));
        check("commands admin gets admin lines",
                WorldMath.commandsLines(playerCmds, adminCmds, true)
                        .size() == 4);
        check("commands admin lines last",
                WorldMath.commandsLines(playerCmds, adminCmds, true)
                        .get(3).contains("/lotus broadcast"));
        check("commands null lists safe",
                WorldMath.commandsLines(null, null, true).isEmpty());
        // Bundled defaults: no-lobby welcome has menu+rtp, no SURVIVAL
        // claim; admin commands section exists with primary forms.
        try {
            String msgs = readText("lotus-world/src/main/resources/messages.yml",
                    "/messages.yml");
            int noLobby = msgs.indexOf("welcome-no-lobby:");
            int npc = msgs.indexOf("npc:", noLobby);
            String section = msgs.substring(noLobby, npc);
            check("welcome-no-lobby has /lotus menu",
                    section.contains("/lotus menu"));
            check("welcome-no-lobby has /lotus rtp",
                    section.contains("/lotus rtp"));
            check("welcome-no-lobby no SURVIVAL claim",
                    !section.contains("SURVIVAL"));
            check("commands-admin section present",
                    msgs.contains("commands-admin:")
                            && msgs.contains("/lotus world")
                            && msgs.contains("<setlobby")
                            && msgs.contains("/lotus broadcast")
                            && msgs.contains("<message>"));
            String cfg = readText("lotus-world/src/main/resources/config.yml",
                    "/config.yml");
            check("config welcome-subtitle-no-lobby primary forms",
                    cfg.contains("welcome-subtitle-no-lobby:")
                            && cfg.contains("/lotus menu")
                            && cfg.contains("/lotus rtp"));
            // One welcome block: title off by default, hologram has
            // no welcome line; compact join/leave/death defaults.
            check("welcome title off by default (one welcome block)",
                    cfg.contains("welcome-title: \"\""));
            check("hologram no duplicate welcome line",
                    !cfg.contains("Welcome! Right-click"));
            // One identity everywhere: &b[level] rank &fName in join,
            // leave, chat, tab, nametag and death.
            check("join format level+rank", cfg.contains(
                    "join-format: \"&a+ &b[{level}] {rank} &f{name}\""));
            check("leave format level+rank", cfg.contains(
                    "leave-format: \"&c- &b[{level}] {rank} &f{name}\""));
            check("chat format level+rank", cfg.contains(
                    "chat-format: \"&b[{level}] {rank} &f{name}&7: &f{message}\""));
            check("tab format level+rank", cfg.contains(
                    "tab-format: \"&b[{level}] {rank} &f{name}\""));
            check("nametag format level+rank", cfg.contains(
                    "nametag-format: \"&b[{level}] {rank} &f{name}\""));
            check("nametag feature on", cfg.contains("nametag: true"));
            check("death format bright", cfg.contains(
                    "death-format: \"&c"));
            check("sidebar purse fabric line",
                    cfg.contains("&7Purse: &6&l{coins_sidebar} &6Coins"));
            check("sidebar rank line", cfg.contains("&7Rank: {rank}"));
            check("sidebar level line no brackets",
                    cfg.contains("&7Level: &6&l{level}"));
            check("sidebar timezone Tehran",
                    cfg.contains("timezone: \"Asia/Tehran\""));
            check("sidebar location line",
                    cfg.contains("&a{world}"));
            check("sidebar objective line",
                    cfg.contains("- \"{objective}\""));
            check("sidebar date+time line",
                    cfg.contains("&7{date} &8\u00b7 &7{time}"));
            check("sidebar players+ping line", cfg.contains(
                    "&7Players: &a{online} &8\u00b7 &7Ping: "
                            + "{ping_colored} &7ms"));
            // Example assignment is commented, no personal default;
            // the permission node stays as the other route.
            check("example assigned friend", cfg.contains(
                    "# ExampleName: \"friend\""));
            check("vip prefix", cfg.contains(
                    "prefix: \"&d&l[VIP]\""));
            check("vip permission node", cfg.contains(
                    "permission: \"lotus.rank.vip\""));
        } catch (Exception e) {
            check("welcome/commands resource tests threw: " + e, false);
        }

        // Lobby templates: exact counts/roles (hand-computed)
        // flat r2 depth3: side 5, 3 layers = 75. Top 25: trim ring 16,
        // path cross 4, accent centre 1, surface corners 4;
        // subsurface 25, core 25.
        check("flat r2 d3 count 75",
                LobbyTemplate.count("flat", 2, 3) == 75);
        Map<String, Integer> flat = LobbyTemplate.roleCounts("flat", 2, 3);
        check("flat roles", flat.get("trim") == 16
                && flat.get("path") == 4 && flat.get("accent") == 1
                && flat.get("surface") == 4
                && flat.get("subsurface") == 25 && flat.get("core") == 25);
        // platform r2 depth2: disc 13/layer = 26. Top: trim 8, path 4,
        // accent 1, surface 0; core 13.
        check("platform r2 d2 count 26",
                LobbyTemplate.count("platform", 2, 2) == 26);
        Map<String, Integer> plat =
                LobbyTemplate.roleCounts("platform", 2, 2);
        check("platform roles", plat.get("trim") == 8
                && plat.get("path") == 4 && plat.get("accent") == 1
                && plat.get("surface") == 0 && plat.get("core") == 13);
        // void-island r3 depth4: top disc 29, cone r2=13, r1=5, tip 1
        // = 48. Top: trim 16, path 8, accent 1 (+1 tip), surface 4;
        // subsurface 13, core 5.
        check("void r3 d4 count 48",
                LobbyTemplate.count("void-island", 3, 4) == 48);
        Map<String, Integer> voidRoles =
                LobbyTemplate.roleCounts("void-island", 3, 4);
        check("void roles", voidRoles.get("trim") == 16
                && voidRoles.get("path") == 8
                && voidRoles.get("accent") == 2
                && voidRoles.get("surface") == 4
                && voidRoles.get("subsurface") == 13
                && voidRoles.get("core") == 5);
        check("none count 0", LobbyTemplate.count("none", 16, 6) == 0);
        check("template aliases", "void-island".equals(
                LobbyTemplate.normalize("Void Island"))
                && "flat".equals(LobbyTemplate.normalize("FLAT"))
                && LobbyTemplate.normalize("castle") == null);
        check("palette cycle wraps", "lotus".equals(LobbyTemplate.cycle(
                LobbyTemplate.PALETTES, "custom", 1))
                && "custom".equals(LobbyTemplate.cycle(
                        LobbyTemplate.PALETTES, "lotus", -1)));
        int[] voidBounds = LobbyTemplate.bounds("void-island", 3, 4);
        check("void bounds", voidBounds[0] == -3 && voidBounds[1] == -4
                && voidBounds[2] == -3 && voidBounds[3] == 3
                && voidBounds[4] == -1 && voidBounds[5] == 3);
        check("void bounds volume 7*4*7=196",
                LobbyTemplate.volume(voidBounds) == 196);
        int[] noneBounds = LobbyTemplate.bounds("none", 2, 3);
        check("none region bounds square",
                LobbyTemplate.volume(noneBounds) == 75);
        // Default template size16 depth6 stays under the 120000 cap;
        // flat max size/depth exceeds it (generation must refuse).
        check("default void under cap",
                LobbyTemplate.count("void-island", 16, 6) < 120000);
        check("flat 48/32 over cap",
                LobbyTemplate.count("flat", 48, 32) == 97 * 97 * 32
                        && LobbyTemplate.count("flat", 48, 32) > 120000);
        // NPC ring: slot0 north facing centre, quarter east facing west
        double[] ring0 = LobbyTemplate.ringSlot(0, 6, 6.0);
        check("ring slot0 north", Math.abs(ring0[0]) < 0.001
                && Math.abs(ring0[1] + 6.0) < 0.001
                && Math.abs(ring0[2]) < 0.001);
        double[] ringQuarter = LobbyTemplate.ringSlot(1, 4, 6.0);
        check("ring quarter east yaw90",
                Math.abs(ringQuarter[0] - 6.0) < 0.001
                        && Math.abs(ringQuarter[1]) < 0.001
                        && Math.abs(ringQuarter[2] - 90.0) < 0.001);
        check("hologram line y", Math.abs(
                LobbyTemplate.hologramLineY(103.4, 2, 0.28)
                        - 102.84) < 0.001);
        check("schematic name valid",
                LobbyTemplate.validFileName("my-lobby_1")
                        && !LobbyTemplate.validFileName("../evil")
                        && !LobbyTemplate.validFileName("Has Space")
                        && !LobbyTemplate.validFileName(""));

        // Schematic JSON roundtrip + strict rejects
        try {
            LobbySchematic.Schematic schem = new LobbySchematic.Schematic();
            schem.name = "test \"quoted\"";
            schem.world = "world";
            schem.sizeX = 3; schem.sizeY = 2; schem.sizeZ = 3;
            schem.originX = 1; schem.originY = 2; schem.originZ = 1;
            schem.minX = -10; schem.minY = 90; schem.minZ = 20;
            schem.hasMin = true;
            schem.includeAir = true;
            schem.blocks.add(new LobbySchematic.BlockEntry(
                    1, 0, 1, "STONE", "minecraft:stone"));
            schem.blocks.add(new LobbySchematic.BlockEntry(
                    0, 1, 0, "AIR", "minecraft:air"));
            String json = LobbySchematic.toJson(schem);
            LobbySchematic.Schematic back =
                    LobbySchematic.fromJson(json, 100);
            check("schematic roundtrip name",
                    back.name.equals("test \"quoted\""));
            check("schematic roundtrip size/origin/min",
                    back.sizeX == 3 && back.originY == 2
                            && back.hasMin && back.minY == 90
                            && back.includeAir);
            check("schematic roundtrip blocks",
                    back.blocks.size() == 2
                            && back.blocks.get(0).material.equals("STONE")
                            && back.blocks.get(1).material.equals("AIR"));
            check("schematic volume", back.volume() == 18);
            boolean rejected = false;
            try {
                LobbySchematic.fromJson("{\"format\":\"other\"}", 100);
            } catch (LobbySchematic.ParseException e) { rejected = true; }
            check("schematic bad format rejected", rejected);
            rejected = false;
            try {
                LobbySchematic.fromJson(json, 1);
            } catch (LobbySchematic.ParseException e) { rejected = true; }
            check("schematic over cap rejected", rejected);
            rejected = false;
            try {
                LobbySchematic.fromJson(json.replace("\"x\": 1, \"y\": 0",
                        "\"x\": 9, \"y\": 0"), 100);
            } catch (LobbySchematic.ParseException e) { rejected = true; }
            check("schematic out of bounds rejected", rejected);
            rejected = false;
            try {
                LobbySchematic.fromJson(json + " garbage", 100);
            } catch (LobbySchematic.ParseException e) { rejected = true; }
            check("schematic trailing rejected", rejected);
            rejected = false;
            try {
                LobbySchematic.fromJson("{not json", 100);
            } catch (LobbySchematic.ParseException e) { rejected = true; }
            check("schematic malformed rejected", rejected);
            // Legacy mod .txt (export + snapshot shapes) still reads,
            // origin = spawn, and re-writes as canonical JSON.
            LobbySchematic.Schematic legacy = LobbySchematic.fromAny(
                    "# lotus lobby schematic v1\n"
                            + "-1 -1 -1 stone\n0 0 0 oak_stairs\n"
                            + "1 0 0 minecraft:glass\n", 100);
            check("legacy schematic size/origin",
                    legacy.sizeX == 3 && legacy.sizeY == 2
                            && legacy.originX == 1
                            && legacy.originY == 1
                            && !legacy.includeAir);
            check("legacy schematic blocks",
                    legacy.blocks.size() == 3
                            && legacy.blocks.get(0).material
                                    .equals("STONE")
                            && legacy.blocks.get(0).x == 0
                            && legacy.blocks.get(2).data
                                    .equals("minecraft:glass"));
            LobbySchematic.Schematic legacySnap = LobbySchematic.fromAny(
                    "minecraft:overworld\n0 -1 0 air\n0 0 0 stone\n",
                    100);
            check("legacy snapshot dimension/air",
                    legacySnap.world.equals("minecraft:overworld")
                            && legacySnap.includeAir
                            && legacySnap.blocks.size() == 2);
            LobbySchematic.Schematic rewritten = LobbySchematic.fromJson(
                    LobbySchematic.toJson(legacy), 100);
            check("legacy rewrites as JSON v1",
                    rewritten.blocks.size() == 3
                            && rewritten.originX == 1);
            rejected = false;
            try {
                LobbySchematic.fromLegacyText("0 0 stone\n", 100);
            } catch (LobbySchematic.ParseException e) { rejected = true; }
            check("legacy malformed rejected", rejected);
            rejected = false;
            try {
                LobbySchematic.fromLegacyText(
                        "0 0 0 stone\n1 0 0 stone\n", 1);
            } catch (LobbySchematic.ParseException e) { rejected = true; }
            check("legacy over cap rejected", rejected);
        } catch (Exception e) {
            check("schematic tests threw: " + e, false);
        }

        // Config writer: comments preserved, keys created
        String yaml = "# top comment\n"
                + "lobby:\n"
                + "  join-to-lobby: true # keep me\n"
                + "  npc-positions: {}\n"
                + "  hologram:\n"
                + "    lines:\n"
                + "      - \"&aOne\"\n"
                + "      - \"&bTwo\"\n"
                + "npc:\n"
                + "  look-at-player: true\n";
        String edited = LobbyConfigWriter.setScalar(yaml,
                new String[]{"lobby", "join-to-lobby"}, "false");
        check("writer scalar replaced", edited.contains(
                "join-to-lobby: false # keep me"));
        check("writer comments preserved",
                edited.startsWith("# top comment")
                        && edited.contains("look-at-player: true"));
        edited = LobbyConfigWriter.setScalar(edited,
                new String[]{"lobby", "npc-positions", "shop"},
                LobbyConfigWriter.quote("world|1|2|3|0|0"));
        check("writer creates under {}",
                edited.contains("npc-positions:\n    shop: 'world|1|2|3|0|0'")
                        && !edited.contains("npc-positions: {}"));
        edited = LobbyConfigWriter.setStringList(edited,
                new String[]{"lobby", "hologram", "lines"},
                Arrays.asList("&cNew 'line'", "&dSecond"));
        check("writer list replaced + quoted",
                edited.contains("- '&cNew ''line'''")
                        && edited.contains("- '&dSecond'")
                        && !edited.contains("&aOne"));
        edited = LobbyConfigWriter.setScalar(edited,
                new String[]{"lobby", "template", "palettes", "custom",
                        "surface"},
                LobbyConfigWriter.quote("STONE"));
        check("writer creates nested section",
                edited.contains("template:\n    palettes:\n"
                        + "      custom:\n        surface: 'STONE'"));
        check("writer keeps npc section after inserts",
                edited.indexOf("npc:") > edited.indexOf("template:"));
        String commented = "lobby:\n"
                + "  palette: \"lotus\"\n"
                + "  # Roles comment for the next key\n"
                + "  # second line\n"
                + "  palettes:\n"
                + "    lotus: {surface: \"STONE\"}\n"
                + "  hologram:\n"
                + "    lines:\n"
                + "      - \"&aOne\"\n"
                + "  # Particles comment\n"
                + "  particles:\n"
                + "    enabled: true\n";
        String commentedEdited = LobbyConfigWriter.setScalar(commented,
                new String[]{"lobby", "palette"},
                LobbyConfigWriter.quote("custom"));
        check("writer keeps comments after scalar leaf",
                commentedEdited.contains("# Roles comment")
                        && commentedEdited.contains("palette: 'custom'"));
        commentedEdited = LobbyConfigWriter.setStringList(commentedEdited,
                new String[]{"lobby", "hologram", "lines"},
                Arrays.asList("&bNew"));
        check("writer keeps comments after list leaf",
                commentedEdited.contains("# Particles comment")
                        && commentedEdited.contains("- '&bNew'")
                        && !commentedEdited.contains("&aOne"));
        String emptyList = LobbyConfigWriter.setStringList(yaml,
                new String[]{"lobby", "hologram", "lines"},
                java.util.Collections.<String>emptyList());
        check("writer empty list", emptyList.contains("lines: []")
                && !emptyList.contains("&aOne"));

        // Bundled lobby setup config/messages present
        try {
            String cfgText = readText(
                    "lotus-world/src/main/resources/config.yml",
                    "/config.yml");
            check("config template section",
                    cfgText.contains("template:")
                            && cfgText.contains("void-island")
                            && cfgText.contains("palettes:")
                            && cfgText.contains("gui-materials:"));
            check("config hologram+particles",
                    cfgText.contains("hologram:")
                            && cfgText.contains("particles:")
                            && cfgText.contains("npc-positions:"));
            String msgText = readText(
                    "lotus-world/src/main/resources/messages.yml",
                    "/messages.yml");
            check("messages setup hint admin",
                    msgText.contains("not-set-admin:")
                            && msgText.contains("/lotus lobby setup"));
            check("messages lobby admin usage",
                    msgText.contains("admin-usage:")
                            && msgText.contains("generate|undo|backup"));
            check("messages claim net signed",
                    msgText.contains("&c-{cost} Coins")
                            && msgText.contains("Bal &6{balance}")
                            && msgText.contains("&a+{refund} Coins"));
            check("messages lobby info two lines",
                    msgText.contains("info-2:"));
            check("messages daily already not dim",
                    msgText.contains("already: \"&eDaily claimed"));
        } catch (Exception e) {
            check("lobby resource tests threw: " + e, false);
        }

        pluginYmlTests("lotus.world.use", "lotus.world.admin",
                new String[]{"lotusworld","lobby","spawn","claim","rtp","rtpback","sethome","home","delhome","back","tpa","tpaccept","tpdeny","daily","boss","rules","commands"});
        // Round 3: chunk-indexed claim lookup (temp SQLite store).
        try {
            java.io.File tmpDb = java.io.File.createTempFile(
                    "lotus-world-test", ".db");
            tmpDb.deleteOnExit();
            WorldStore store = new WorldStore(tmpDb,
                    java.util.logging.Logger.getLogger("test"));
            java.util.UUID owner = java.util.UUID.randomUUID();
            WorldStore.Claim c1 = store.addClaim(owner, "world",
                    new WorldMath.ClaimBox(0, 0, 31, 31), 1024);
            store.addClaim(owner, "world",
                    new WorldMath.ClaimBox(1000, 1000, 1063, 1063), 4096);
            store.addClaim(owner, "world_nether",
                    new WorldMath.ClaimBox(0, 0, 31, 31), 1024);
            check("claim index hit",
                    store.claimAt("world", 16, 16) == c1);
            check("claim index edge hit",
                    store.claimAt("world", 31, 31) == c1);
            check("claim index miss",
                    store.claimAt("world", 32, 16) == null);
            check("claim index world separate",
                    store.claimAt("world_nether", 16, 16) != c1
                            && store.claimAt("world_nether", 16, 16) != null);
            check("claim index negative coords",
                    store.claimAt("world", -1, -1) == null);
            check("claimsNear finds buffered",
                    store.claimsNear("world", 40, 16, 16).contains(c1));
            check("claimsNear far empty",
                    store.claimsNear("world", 500, 500, 16).isEmpty());
            check("claim index remove", store.removeClaim(c1.id)
                    && store.claimAt("world", 16, 16) == null);
            store.close();
            tmpDb.delete();
        } catch (Exception e) {
            check("claim index tests threw: " + e, false);
        }
        // Boss: exact damage split, qualifier, key, cooldown.
        // Pool 12000, damage 297+3: shares 11880+120 = 12000 exact.
        long[] bossShares = WorldMath.splitPoolByDamage(12000,
                new double[]{297, 3});
        check("boss split 297/3 exact",
                bossShares[0] == 11880 && bossShares[1] == 120
                        && bossShares[0] + bossShares[1] == 12000);
        // Largest remainder: pool 10 over 3 equal = 4+3+3, tie to first.
        long[] bossTie = WorldMath.splitPoolByDamage(10,
                new double[]{1, 1, 1});
        check("boss split tie exact",
                bossTie[0] == 4 && bossTie[1] == 3 && bossTie[2] == 3);
        // Small pool over many fighters never overpays: 10 over 20.
        double[] twenty = new double[20];
        java.util.Arrays.fill(twenty, 1.0);
        long bossSum = 0;
        for (long s : WorldMath.splitPoolByDamage(10, twenty)) bossSum += s;
        check("boss split small pool exact", bossSum == 10);
        check("boss split zero pool",
                WorldMath.splitPoolByDamage(0, new double[]{5})[0] == 0);
        // Qualifier: 1% of max(HP 300, credited). 3 damage qualifies
        // at full credited 300; 2.9 does not; environmental damage
        // (credited only 10) does not lower the bar below 3.
        check("boss qualifier 3 of 300",
                WorldMath.bossFighterQualifies(3, 300, 300, 1));
        check("boss qualifier 2.9 of 300 fails",
                !WorldMath.bossFighterQualifies(2.9, 300, 300, 1));
        check("boss qualifier env damage no mint",
                !WorldMath.bossFighterQualifies(2, 300, 10, 1)
                        && WorldMath.bossFighterQualifies(3, 300, 10, 1));
        // Healing past max HP raises the bar: credited 600, 1% = 6.
        check("boss qualifier healed bar",
                !WorldMath.bossFighterQualifies(5, 300, 600, 1)
                        && WorldMath.bossFighterQualifies(6, 300, 600, 1));
        check("boss qualifier 0 percent any damage",
                WorldMath.bossFighterQualifies(0.1, 300, 300, 0)
                        && !WorldMath.bossFighterQualifies(0, 300, 300, 0));
        // Overkill cap: final 500 on 40 HP left credits 40.
        check("boss credited overkill cap",
                WorldMath.creditedBossDamage(500, 40) == 40
                        && WorldMath.creditedBossDamage(10, 40) == 10
                        && WorldMath.creditedBossDamage(10, 0) == 0);
        // Key: summoner always; others once per 20h cooldown.
        long bossNow = 100000000L;
        long bossCd = 20L * 60L * 60000L;
        check("boss key summoner always",
                WorldMath.bossKeyEligible(bossNow, bossNow, bossCd, true));
        check("boss key on cooldown denied",
                !WorldMath.bossKeyEligible(bossNow, bossNow + 1000,
                        bossCd, false));
        check("boss key after cooldown",
                WorldMath.bossKeyEligible(bossNow, bossNow + bossCd,
                        bossCd, false));
        check("boss key never rewarded",
                WorldMath.bossKeyEligible(0, bossNow, bossCd, false));
        check("boss cooldown left 20h",
                WorldMath.bossCooldownLeftMs(bossNow, bossNow, 1200)
                        == bossCd);
        // Coin Boost on top of exact share: +10% of 120 = 132, cap 75%.
        check("boss boost floor + cap",
                WorldMath.boostedCoins(120, 10) == 132
                        && WorldMath.boostedCoins(100, 500) == 175
                        && WorldMath.boostedCoins(100, Double.NaN) == 100);

        // ---- Lore standard (docs/LORE-STANDARD.md): every World
        // GUI card line <= 32 visible chars, <= 8 lore lines, plain
        // words (no jargon/abbreviations), exact numbers, rebuild
        // idempotent. Builders are shared Paper + mod, so these
        // checks cover both platforms' wording.
        java.util.List<String[]> loreCards =
                new java.util.ArrayList<String[]>();
        java.util.List<String> loreTitles =
                new java.util.ArrayList<String>();
        // Boss: defaults (pool 12000, HP 300, cooldown 20h, 1%).
        loreCards.add(WorldMath.Lore.bossHeader(12000, true, false, 1200));
        loreCards.add(WorldMath.Lore.bossHeader(24000, true, true, 1200));
        loreCards.add(WorldMath.Lore.bossHeader(0, false, false, 0));
        // Boss extremes: max config pool scaled, max HP, year cooldown.
        loreCards.add(WorldMath.Lore.bossHeader(
                2000000000000L, true, true, 60L * 24L * 365L));
        loreCards.add(WorldMath.Lore.bossSummon(300, 0));
        loreCards.add(WorldMath.Lore.bossSummon(1000000, 1000000));
        loreCards.add(WorldMath.Lore.bossSummon(300.5, 12.25));
        loreCards.add(WorldMath.Lore.bossClock(false, 0, false));
        loreCards.add(WorldMath.Lore.bossClock(true, 19L * 3600000L
                + 5L * 60000L, false));
        loreCards.add(WorldMath.Lore.bossClock(false, 30000, true));
        loreCards.add(WorldMath.Lore.bossClock(false,
                365L * 24L * 3600000L, false));
        loreCards.add(WorldMath.Lore.bossLegend(1, 0));
        loreCards.add(WorldMath.Lore.bossLegend(0, 500));
        loreCards.add(WorldMath.Lore.bossLegend(99.9999, 2000000000000L));
        loreTitles.add(WorldMath.Lore.bossSummonTitle(true));
        loreTitles.add(WorldMath.Lore.bossSummonTitle(false));
        loreTitles.add(WorldMath.Lore.bossClockTitle(true));
        loreTitles.add(WorldMath.Lore.bossClockTitle(false));
        // Lobby frame/headers, incl. over-cap confirm extremes.
        loreCards.add(WorldMath.Lore.lobbyLegend());
        loreCards.add(WorldMath.Lore.lobbyHeaderMain(true));
        loreCards.add(WorldMath.Lore.lobbyHeaderMain(false));
        loreCards.add(WorldMath.Lore.lobbyHeaderProtection(32));
        loreCards.add(WorldMath.Lore.lobbyHeaderProtection(10000));
        loreCards.add(WorldMath.Lore.lobbyHeaderPositions(true));
        loreCards.add(WorldMath.Lore.lobbyHeaderPositions(false));
        loreCards.add(WorldMath.Lore.lobbyHeaderMaterials(
                "Subsurface", "End Stone Bricks"));
        loreCards.add(WorldMath.Lore.lobbyHeaderHologram());
        loreCards.add(WorldMath.Lore.lobbyHeaderConfirm(5000, 120000));
        loreCards.add(WorldMath.Lore.lobbyHeaderConfirm(301088, 120000));
        loreCards.add(WorldMath.Lore.lobbyHeaderConfirm(
                999999999L, 999999998L));
        // Lobby main page.
        loreCards.add(WorldMath.Lore.templateCard());
        loreCards.add(WorldMath.Lore.sizeCard(301088));
        loreCards.add(WorldMath.Lore.sizeCard(999999999999L));
        loreCards.add(WorldMath.Lore.depthCard());
        loreCards.add(WorldMath.Lore.paletteCard(
                "Grass Block", "Purple Concrete"));
        loreCards.add(WorldMath.Lore.materialsCard());
        loreCards.add(WorldMath.Lore.protectionCard(32));
        loreCards.add(WorldMath.Lore.protectionCard(10000));
        loreCards.add(WorldMath.Lore.positionsCard());
        loreCards.add(WorldMath.Lore.joinSpawnCard(true));
        loreCards.add(WorldMath.Lore.joinSpawnCard(false));
        loreCards.add(WorldMath.Lore.hologramCard(3));
        loreCards.add(WorldMath.Lore.hologramCard(32));
        loreCards.add(WorldMath.Lore.particlesCard(true, "End Rod"));
        loreCards.add(WorldMath.Lore.particlesCard(false,
                "Gust Emitter Large"));
        loreCards.add(WorldMath.Lore.generateCard("Void Island", 5000));
        loreCards.add(WorldMath.Lore.backupCard());
        loreCards.add(WorldMath.Lore.undoCard(true));
        loreCards.add(WorldMath.Lore.undoCard(false));
        loreCards.add(WorldMath.Lore.exportCard());
        loreCards.add(WorldMath.Lore.infoCard());
        loreCards.add(WorldMath.Lore.goToLobbyCard());
        loreTitles.add(WorldMath.Lore.titleTemplate("Void Island"));
        loreTitles.add(WorldMath.Lore.titleSize(48));
        loreTitles.add(WorldMath.Lore.titleDepth(1));
        loreTitles.add(WorldMath.Lore.titleDepth(32));
        loreTitles.add(WorldMath.Lore.titlePalette("Custom"));
        loreTitles.add(WorldMath.Lore.titleHologram(true));
        loreTitles.add(WorldMath.Lore.titleHologram(false));
        // Protection toggles: every key, both states.
        String[] protectionKeys = {"break", "place", "pvp", "hunger",
                "interact", "bucket", "mob-damage", "fall-damage",
                "environment-damage", "explosions", "pistons", "fluid",
                "fire", "mob-spawn", "item-drop", "item-pickup"};
        for (String key : protectionKeys) {
            loreCards.add(WorldMath.Lore.protectionToggle(key, true));
            loreCards.add(WorldMath.Lore.protectionToggle(key, false));
            loreTitles.add(WorldMath.Lore.protectionTitle(key));
        }
        // Positions / materials / hologram / confirm.
        loreCards.add(WorldMath.Lore.setSpawnCard());
        loreCards.add(WorldMath.Lore.ringCard(6, 6.0));
        loreCards.add(WorldMath.Lore.ringCard(14, 64));
        loreCards.add(WorldMath.Lore.characterCard(true));
        loreCards.add(WorldMath.Lore.characterCard(false));
        loreTitles.add(WorldMath.Lore.titleCharacter("Survival"));
        loreTitles.add(WorldMath.Lore.titleCharacter(
                "A Very Long Custom Character Name"));
        loreCards.add(WorldMath.Lore.roleCard("End Stone Bricks"));
        loreCards.add(WorldMath.Lore.materialCard("Subsurface"));
        loreTitles.add(WorldMath.Lore.titleRole("Subsurface", true));
        loreTitles.add(WorldMath.Lore.titleMaterial("End Stone Bricks"));
        loreCards.add(WorldMath.Lore.hologramToggleCard(true));
        loreCards.add(WorldMath.Lore.hologramToggleCard(false));
        loreCards.add(WorldMath.Lore.heightCard());
        loreCards.add(WorldMath.Lore.spacingCard());
        loreCards.add(WorldMath.Lore.addLineCard(8));
        loreCards.add(WorldMath.Lore.addLineCard(32));
        loreCards.add(WorldMath.Lore.respawnTextCard());
        loreCards.add(WorldMath.Lore.lineCard(
                "&d&l\u2726 LOTUS \u2726"));
        loreCards.add(WorldMath.Lore.lineCard(
                "A very long floating line that keeps going and going"));
        loreTitles.add(WorldMath.Lore.titleHeight(3.4));
        loreTitles.add(WorldMath.Lore.titleHeight(-16));
        loreTitles.add(WorldMath.Lore.titleSpacing(0.28));
        loreCards.add(WorldMath.Lore.confirmGenerateCard(
                "Void Island", 16, 6, "Lotus", 5000, true));
        loreCards.add(WorldMath.Lore.confirmGenerateCard(
                "Flat", 48, 32, "Custom", 301088, false));
        String[] banned = {"pvp", "npc", "json", "config.yml", "schematic",
                "dmg", " hp", "op bypass", "30m", "20h", "max-blocks",
                "radius)", "offset", "hologram", "role", "snapshot"};
        int loreLineCount = 0;
        for (String[] card : loreCards) {
            check("lore card <= 8 lines", card.length <= 8);
            for (String line : card) {
                loreLineCount++;
                check("lore line <= 32 visible: " + line,
                        WorldMath.Lore.visibleLength(line) <= 32);
                String plain = WorldMath.Lore.stripCodes(line)
                        .toLowerCase(java.util.Locale.ROOT);
                for (String bad : banned) {
                    check("lore no jargon '" + bad + "': " + line,
                            !plain.contains(bad));
                }
            }
        }
        for (String title : loreTitles) {
            loreLineCount++;
            check("lore title <= 32 visible: " + title,
                    WorldMath.Lore.visibleLength(title) <= 32);
            String plain = WorldMath.Lore.stripCodes(title)
                    .toLowerCase(java.util.Locale.ROOT);
            for (String bad : banned) {
                check("lore title no jargon '" + bad + "': " + title,
                        !plain.contains(bad));
            }
        }
        check("lore cards enumerated", loreCards.size() >= 70
                && loreLineCount >= 200);
        // Exact numbers on the default boss card (config defaults:
        // pool 12000, HP 300, cooldown 20 hours, key to top fighter).
        String[] bossHead = WorldMath.Lore.bossHeader(12000, true,
                false, 1200);
        check("boss header pool exact",
                bossHead[0].contains("+12,000 Coins"));
        check("boss header key exact",
                bossHead[1].contains("Top fighter")
                        && bossHead[1].contains("Common Crate Key"));
        check("boss header cooldown words",
                bossHead[2].contains("20 hours"));
        String[] summon = WorldMath.Lore.bossSummon(300, 0);
        check("boss summon health exact, no plus",
                summon[0].equals("&7Health: &c300"));
        check("boss summon footer last",
                summon[summon.length - 1]
                        .equals(WorldMath.Lore.BOSS_FOOTER));
        check("boss legend level xp none",
                WorldMath.Lore.bossLegend(1, 0)[4].contains("None"));
        check("boss legend level xp scaled shown",
                WorldMath.Lore.bossLegend(1, 500)[4].contains("+500"));
        check("duration words",
                WorldMath.Lore.durationWords(1200).equals("20 hours")
                        && WorldMath.Lore.durationWords(90)
                                .equals("1 hour 30 minutes")
                        && WorldMath.Lore.durationWords(45)
                                .equals("45 minutes")
                        && WorldMath.Lore.durationWords(1500)
                                .equals("1 day 1 hour")
                        && WorldMath.Lore.remainingWords(30000)
                                .equals("1 minute"));
        check("decimal exact",
                WorldMath.Lore.decimal(6.0).equals("6")
                        && WorldMath.Lore.decimal(3.4).equals("3.4")
                        && WorldMath.Lore.decimal(0.28).equals("0.28")
                        && WorldMath.Lore.decimal(1000000)
                                .equals("1,000,000"));
        // Idempotent rebuild: builders are pure, and withFooter
        // strips duplicated footers before re-adding, so building
        // the same card 10 times gives identical lore every time.
        String[] rebuilt = WorldMath.Lore.bossSummon(300, 50);
        boolean idempotent = true;
        for (int i = 0; i < 10; i++) {
            String[] again = WorldMath.Lore.withFooter(rebuilt,
                    WorldMath.Lore.BOSS_FOOTER);
            if (!java.util.Arrays.equals(rebuilt, again)) {
                idempotent = false;
            }
            rebuilt = again;
        }
        check("lore rebuild idempotent 10x", idempotent);
        String[] duplicated = {"&7Health: &c300", "",
                WorldMath.Lore.BOSS_FOOTER, "",
                WorldMath.Lore.BOSS_FOOTER};
        String[] cleaned = WorldMath.Lore.withFooter(duplicated,
                WorldMath.Lore.BOSS_FOOTER);
        check("lore duplicated footer cleaned",
                cleaned.length == 3
                        && cleaned[2].equals(WorldMath.Lore.BOSS_FOOTER));
        check("lore builder pure",
                java.util.Arrays.equals(
                        WorldMath.Lore.bossSummon(300, 0),
                        WorldMath.Lore.bossSummon(300, 0))
                        && java.util.Arrays.equals(
                                WorldMath.Lore.protectionToggle("pvp", true),
                                WorldMath.Lore.protectionToggle("pvp", true)));

        System.out.println("WorldLogicTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) System.exit(1);
    }
    static String readText(String path, String resource) throws Exception {
        java.io.File f = new java.io.File(path);
        if (f.exists()) {
            return new String(java.nio.file.Files.readAllBytes(f.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
        }
        java.io.InputStream in =
                WorldLogicTest.class.getResourceAsStream(resource);
        java.io.ByteArrayOutputStream buf =
                new java.io.ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
        in.close();
        return new String(buf.toByteArray(),
                java.nio.charset.StandardCharsets.UTF_8);
    }
    // plugin.yml permission audit: player node default true, admin
    // node default op (never true), admin grants the use node as a
    // child, and every short-alias command is declared.
    static void pluginYmlTests(String useNode, String adminNode,
                               String[] commands) {
        try {
            java.io.File ymlFile = new java.io.File("lotus-world",
                    "src/main/resources/plugin.yml");
            String text;
            if (ymlFile.exists()) {
                text = new String(java.nio.file.Files.readAllBytes(
                        ymlFile.toPath()),
                        java.nio.charset.StandardCharsets.UTF_8);
            } else {
                java.io.InputStream in = WorldLogicTest.class
                        .getResourceAsStream("/plugin.yml");
                java.io.ByteArrayOutputStream buf =
                        new java.io.ByteArrayOutputStream();
                byte[] chunk = new byte[4096];
                int n;
                while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
                in.close();
                text = new String(buf.toByteArray(),
                        java.nio.charset.StandardCharsets.UTF_8);
            }
            java.util.Map<String, String> defaults =
                    new java.util.HashMap<String, String>();
            java.util.Set<String> children = new java.util.HashSet<String>();
            java.util.Set<String> declared = new java.util.HashSet<String>();
            String section = "", current = "";
            boolean inChildren = false;
            for (String line : text.split("\n")) {
                if (line.startsWith("#") || line.trim().isEmpty()) continue;
                if (!line.startsWith(" ")) {
                    section = line.split(":")[0].trim();
                    current = ""; inChildren = false;
                    continue;
                }
                if (line.startsWith("  ") && !line.startsWith("    ")) {
                    current = line.trim().split(":")[0].trim();
                    inChildren = false;
                    if ("commands".equals(section)) declared.add(current);
                    continue;
                }
                String trimmed = line.trim();
                if ("permissions".equals(section)
                        && trimmed.startsWith("default:")) {
                    defaults.put(current,
                            trimmed.substring("default:".length()).trim());
                    inChildren = false;
                } else if ("permissions".equals(section)
                        && trimmed.equals("children:")) {
                    inChildren = true;
                } else if (inChildren && trimmed.endsWith(": true")) {
                    children.add(current + ">" + trimmed.split(":")[0].trim());
                }
            }
            check("plugin.yml " + useNode + " default true",
                    "true".equals(defaults.get(useNode)));
            check("plugin.yml " + adminNode + " default op",
                    "op".equals(defaults.get(adminNode)));
            check("plugin.yml no admin node default true",
                    !"true".equals(defaults.get(adminNode)));
            check("plugin.yml " + adminNode + " child " + useNode,
                    children.contains(adminNode + ">" + useNode));
            for (String cmd : commands) {
                check("plugin.yml command " + cmd, declared.contains(cmd));
            }
        } catch (Exception e) {
            check("plugin.yml tests threw: " + e, false);
        }
    }

}
