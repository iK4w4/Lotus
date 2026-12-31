package io.github.ik4w4.lotus.modules.core;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.core.gui.MenuLayout;
import io.github.ik4w4.lotus.core.level.LevelCurve;
import io.github.ik4w4.lotus.platform.Cfg;
import io.github.ik4w4.lotus.platform.Cmd;
import io.github.ik4w4.lotus.platform.Data;
import io.github.ik4w4.lotus.platform.Gui;
import io.github.ik4w4.lotus.platform.It;
import io.github.ik4w4.lotus.platform.Lotus;
import io.github.ik4w4.lotus.platform.Perm;
import io.github.ik4w4.lotus.platform.Txt;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;

/**
 * LotusCore for Fabric/NeoForge 26.3 (common code, no loader imports).
 * Coins economy, Level 1..120 with prize roadmap, menu hub GUI.
 * Numbers are the Paper config.yml defaults (normal difficulty base);
 * pure math is compile-included from the Paper tree (CoinMath, LevelCurve).
 * Data keys: coins, level.xp, level.claimed, name.
 */
public final class CoreModule implements Lotus.Module {

    public static final long STARTING_BALANCE = 1000L;
    public static final long MAX_BALANCE = CoinMath.DEFAULT_MAX_BALANCE; // 100T
    public static final int TELEKINESIS_UNLOCK_LEVEL = 6;
    /** Paper level.telekinesis-unlock-level. */
    public static int telekinesisUnlockLevel() {
        return (int) Math.max(1, Cfg.lng("level.telekinesis-unlock-level",
                TELEKINESIS_UNLOCK_LEVEL));
    }
    /** Paper level defaults: XP 40/18/1.2, prize 100/15/1/0.015 + milestones,
     *  discount 0.15/level capped 15. Cum XP to 120 = 796,729;
     *  lifetime prize = 1,642,293 Coins (normal base). */
    public static final LevelCurve CURVE = new LevelCurve(
            120, 40.0, 18.0, 1.2, 100.0, 15.0, 1.0, 0.015, 0.15, 15.0);

    @Override public String id() { return "lotuscore"; }

    // ---------- static API for other modules ----------

    public static Data data(ServerPlayer p) { return Data.of(p.getUUID()); }
    public static String name(ServerPlayer p) { return p.getName().getString(); }
    public static long coinsOf(ServerPlayer p) { return data(p).coins(); }
    public static long levelXpOf(ServerPlayer p) { return data(p).getLong("level.xp", 0); }
    public static int levelOf(ServerPlayer p) { return CURVE.levelForXp(levelXpOf(p)); }
    public static double discountOf(ServerPlayer p) {
        return CURVE.discountPercentForLevel(levelOf(p));
    }
    public static String formatCoins(long amount) { return CoinMath.format(amount); }
    /** Prize shown/granted at live difficulty (Paper scaledPrizeCoinsForLevel). */
    static long scaledPrize(int level) {
        return Cfg.scaleCoins(CURVE.prizeCoinsForLevel(level));
    }
    public static String compactCoins(long amount) { return CoinMath.formatCompact(amount); }

    /**
     * Award Level XP. Pays every crossed level's prize exactly once
     * (level.claimed guards repeats), broadcasts the celebration and
     * returns the new level. Prizes scale per level by difficulty
     * coins, exactly like Paper LevelService.
     */
    public static int addLevelXp(ServerPlayer p, long amount) {
        return addLevelXp(p, amount, false);
    }
    /** exact=true: admin grant, no difficulty scaling. */
    public static int addLevelXp(ServerPlayer p, long amount, boolean exact) {
        if (p == null || amount <= 0) return p == null ? 1 : levelOf(p);
        if (!exact) amount = Cfg.scaleLevelXp(amount);
        Data d = data(p);
        long oldXp = d.getLong("level.xp", 0);
        int oldLevel = CURVE.levelForXp(oldXp);
        long cap = CURVE.cumulativeXpForLevel(CURVE.getMaxLevel());
        long newXp = Math.min(cap, oldXp + Math.min(amount, cap));
        int newLevel = CURVE.levelForXp(newXp);
        // Paper parity: current level counts as claimed (legacy
        // data), prizes never pay twice after set-down/reset.
        int claimed = Math.max((int) d.getLong("level.claimed", 1), oldLevel);
        long prize = 0;
        long milestoneBonus = 0;
        int milestoneLevel = 0;
        for (int l = Math.max(claimed + 1, 2); l <= newLevel; l++) {
            prize += scaledPrize(l);
            if (CURVE.milestoneBonusForLevel(l) > 0) {
                milestoneBonus += Cfg.scaleCoins(
                        CURVE.milestoneBonusForLevel(l));
                milestoneLevel = l;
            }
        }
        // Persist XP + claimed before paying, so a crash cannot double-pay.
        d.setLong("level.xp", newXp);
        if (newLevel > claimed) d.setLong("level.claimed", newLevel);
        long paid = 0;
        if (prize > 0) paid = Lotus.coins(p, prize, "level prize");
        long discarded = amount - (newXp - oldXp);
        if (discarded > 0 && !exact) {
            Lotus.msg(p, "&e⚠ Level XP cap Level " + CURVE.getMaxLevel()
                    + ": &f" + formatCoins(discarded) + " &eXP discarded");
        }
        if (newLevel > oldLevel) celebrate(p, oldLevel, newLevel, paid, milestoneLevel, milestoneBonus);
        return newLevel;
    }

    private static void celebrate(ServerPlayer p, int oldLevel, int newLevel,
                                  long prize, int milestoneLevel, long milestoneBonus) {
        // Banner only when the level reached IS a milestone; crossing
        // Lv10 on the way to Lv24 is not a "Level 24 milestone".
        if (milestoneLevel == newLevel && milestoneBonus > 0) {
            Lotus.broadcast("&d&m                                        ");
            Lotus.broadcast("&d&l✦ MILESTONE ✦");
            Lotus.broadcast("&f" + name(p) + " &7reached &b&lLevel " + newLevel + "&7!");
            Lotus.broadcast("&fPrize: &6+" + formatCoins(prize) + " Coins");
            Lotus.broadcast("&d&m                                        ");
        } else {
            Lotus.broadcast("&d&l✦ &f" + name(p) + " &7reached &b&lLevel "
                    + newLevel + "&7! Prize &6+" + formatCoins(prize) + " Coins");
        }
        if (newLevel - oldLevel > 1) {
            Lotus.msg(p, "&d&l✦ Level " + oldLevel + " -> " + newLevel + " ✦"
                    + " &7· total prize &6+" + formatCoins(prize) + " Coins"
                    + (milestoneBonus > 0 && milestoneLevel != newLevel
                            ? " &7(includes Level " + milestoneLevel + " milestone &6+"
                                    + formatCoins(milestoneBonus) + "&7)" : ""));
        }
        if (oldLevel < telekinesisUnlockLevel() && newLevel >= telekinesisUnlockLevel()) {
            Lotus.msg(p, "&d✦ Telekinesis &a✔ unlocked &7· &e/lotus telekinesis");
        }
        p.sendSystemMessage(Txt.c("&d&l✦ Level " + newLevel
                + " &7· &6+" + formatCoins(prize) + " Coins"), true);
    }

    public static String bar(double fraction, int width) {
        int filled = (int) Math.round(Math.max(0, Math.min(1, fraction)) * width);
        String full = Cfg.get("level.progress-bar-filled", "|");
        String empty = Cfg.get("level.progress-bar-empty", "-");
        return "&b" + full.repeat(filled) + "&7" + empty.repeat(width - filled);
    }

    static String progressBar(ServerPlayer p) {
        long xp = levelXpOf(p);
        int level = CURVE.levelForXp(xp);
        int width = (int) Math.max(1, Math.min(22,
                Cfg.lng("level.progress-bar-width", 20)));
        if (level >= CURVE.getMaxLevel()) return bar(1.0, width);
        long into = CURVE.xpIntoLevel(xp);
        long needed = CURVE.xpNeededForLevel(level + 1);
        return bar(needed <= 0 ? 1.0 : (double) into / needed, width);
    }

    public static String discountText(ServerPlayer p) {
        double d = discountOf(p);
        return d == Math.floor(d) ? Long.toString((long) d)
                : String.format(java.util.Locale.ROOT, "%.2f", d).replaceAll("0+$", "").replaceAll("\\.$", "");
    }

    // ---------- lifecycle ----------

    @Override public void onJoin(ServerPlayer p) {
        Data d = data(p);
        d.set("name", name(p));
        if (d.get("coins", null) == null) d.setLong("coins", Cfg.scaleCoins(Math.max(0, Cfg.lng("economy.starting-balance", STARTING_BALANCE))));
        // Welcome text is WorldModule's one block; no duplicate here.
        if (!Cfg.bool("setup.completed", false)
                && Cfg.bool("setup.prompt-admins", true)
                && Perm.has(p, Perm.ADMIN))
            Lotus.msg(p, Cfg.msg("setup-prompt"));
    }

    // ---------- commands ----------

    private interface PlayerCmd { void run(ServerPlayer p); }

    private static int playerOnly(CommandSourceStack src, PlayerCmd cmd) {
        ServerPlayer p = src.getPlayer();
        if (p == null) {
            src.sendSystemMessage(Txt.c("&cOnly players can use this command."));
            return 0;
        }
        cmd.run(p);
        return 1;
    }

    private static boolean admin(CommandSourceStack src) {
        ServerPlayer p = src.getPlayer();
        return p == null || Lotus.isOp(p); // console counts as admin
    }

    @Override public void commands(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("lotus")
                .executes(ctx -> playerOnly(ctx.getSource(), CoreModule::openMenu))
                .then(Commands.literal("menu")
                        .executes(ctx -> playerOnly(ctx.getSource(), CoreModule::openMenu)))
                .then(balanceNode())
                .then(payNode())
                .then(levelNode())
                .then(Commands.literal("help")
                        .executes(ctx -> { help(ctx.getSource()); return 1; }))
                .then(Commands.literal("commands")
                        .executes(ctx -> { help(ctx.getSource()); return 1; }))
                .then(Commands.literal("version")
                        .executes(ctx -> { version(ctx.getSource()); return 1; }))
                .then(broadcastNode())
                .then(Commands.literal("reload").requires(Cmd.perm(Perm.ADMIN))
                        .executes(ctx -> {
                            if (!Perm.require(ctx.getSource(), Perm.ADMIN)) return 0;
                            String diff = Cfg.reload();
                            ctx.getSource().sendSystemMessage(Txt.c(
                                    "&a✔ Lotus config reloaded &7· difficulty &f" + diff));
                            return 1;
                        }))
                .then(difficultyNode())
                .then(ecoNode())
                .then(setupNode())
                .then(presetNode())
                .then(featuresNode())
                .then(configNode())
                .then(playerNode())
                .then(Commands.literal("admin").requires(Cmd.perm(Perm.ADMIN))
                        .executes(ctx -> {
                            if (!Perm.require(ctx.getSource(), Perm.ADMIN)) return 0;
                            ServerPlayer p = ctx.getSource().getPlayer();
                            if (p != null) { openAdminHub(p); return 1; }
                            return Cmd.usage(ctx.getSource(),
                                    "&d&l✦ Lotus admin",
                                    "&e/lotus setup &7· &e/lotus preset &7<profile>"
                                            + " &7· &e/lotus features",
                                    "&e/lotus eco &7<give|take|set|reset> <player> [amount]",
                                    "&e/lotus level admin &7<add|set|reset> <player> [amount]",
                                    "&e/lotus skills admin &7<add|set|reset|key> ...",
                                    "&e/lotus chance admin key give &7<player> [amount] [tier]",
                                    "&e/lotus world boss reset &7<player>",
                                    "&e/lotus world claim &7<list|remove> ...",
                                    "&e/lotus difficulty &7<preset> &7· &e/lotus reload"
                                            + " &7· &e/lotus version",
                                    "&e/lotus broadcast &7<message>");
                        })
                        .then(ecoNode())
                        .then(levelAdminNode())
                        .then(setupNode())
                        .then(presetNode())
                        .then(featuresNode())
                        .then(configNode())
                        .then(playerNode())
                        .then(difficultyNode())
                        .then(broadcastNode())));
        // Short aliases (Paper commands.short-aliases)
        if (!Cfg.shortAliases()) return;
        d.register(Commands.literal("menu")
                .executes(ctx -> playerOnly(ctx.getSource(), CoreModule::openMenu)));
        d.register(balanceNode());
        d.register(balanceNode("bal"));
        d.register(balanceNode("purse"));
        d.register(payNode());
        d.register(levelNode());
        d.register(levelNode("levels"));
        d.register(Commands.literal("commands")
                .executes(ctx -> { help(ctx.getSource()); return 1; }));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> balanceNode() {
        return balanceNode("balance");
    }

    private static LiteralArgumentBuilder<CommandSourceStack> balanceNode(String literal) {
        return Commands.literal(literal)
                .executes(ctx -> playerOnly(ctx.getSource(), p -> {
                    if (!Perm.require(p, Perm.USE)) return;
                    if (!Cfg.feat("balance")) {
                        Lotus.msg(p, Cfg.msg("feature-disabled")); return;
                    }
                    Lotus.msg(p, "&fPurse: &6" + formatCoins(coinsOf(p)) + " Coins");
                }))
                .then(Cmd.player()
                        .executes(ctx -> {
                            String target = StringArgumentType.getString(ctx, "player");
                            ServerPlayer self = ctx.getSource().getPlayer();
                            ServerPlayer t = Cmd.resolve(ctx.getSource(), target);
                            if (t == null) {
                                ctx.getSource().sendSystemMessage(Txt.c(
                                        "&cUnknown player: &f" + target + "&c. They must be online."));
                                return 0;
                            }
                            if (self != null && !self.getUUID().equals(t.getUUID())
                                    && !Perm.has(self, Perm.BALANCE_OTHERS)) {
                                Lotus.msg(self, Cfg.msg("no-permission"));
                                return 0;
                            }
                            String msg = self != null && self.getUUID().equals(t.getUUID())
                                    ? "&fPurse: &6" + formatCoins(coinsOf(t)) + " Coins"
                                    : "&f" + name(t) + " &7purse: &6"
                                            + formatCoins(coinsOf(t)) + " Coins";
                            ctx.getSource().sendSystemMessage(Txt.c(msg));
                            return 1;
                        }));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> payNode() {
        return Commands.literal("pay")
                .executes(ctx -> { ctx.getSource().sendSystemMessage(Txt.c(
                        "&7Usage: &e/lotus pay &7<player> <amount>")); return 1; })
                .then(Cmd.player()
                        .then(Commands.argument("amount", Cmd.wordArg())
                                .executes(ctx -> playerOnly(ctx.getSource(), p -> pay(p,
                                        StringArgumentType.getString(ctx, "player"),
                                        StringArgumentType.getString(ctx, "amount"))))));
    }

    private static final java.util.Map<java.util.UUID, Long> LAST_PAY =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static void pay(ServerPlayer p, String targetName, String amountText) {
        if (!Perm.require(p, Perm.USE)) return;
        if (!Cfg.feat("pay")) { Lotus.msg(p, Cfg.msg("feature-disabled")); return; }
        long amount = CoinMath.parseAmount(amountText);
        long payMin = Math.max(1, Cfg.lng("economy.pay.min-amount", 1));
        long payMax = Cfg.lng("economy.pay.max-amount", 0);
        if (amount > 0 && amount < payMin) {
            Lotus.msg(p, "&cMinimum payment is &6" + formatCoins(payMin)
                    + " Coins&c.");
            return;
        }
        if (payMax > 0 && amount > payMax) {
            Lotus.msg(p, "&cMaximum payment is &6" + formatCoins(payMax)
                    + " Coins&c.");
            return;
        }
        long cooldown = Cfg.lng("economy.pay.cooldown-seconds", 0);
        if (cooldown > 0 && !Perm.has(p, Perm.ADMIN)) {
            long waitMs = LAST_PAY.getOrDefault(p.getUUID(), 0L)
                    + cooldown * 1000L - System.currentTimeMillis();
            if (waitMs > 0) {
                Lotus.msg(p, "&cWait &f" + ((waitMs + 999) / 1000)
                        + "s &cbefore paying again.");
                return;
            }
        }
        if (amount <= 0) {
            Lotus.msg(p, "&cInvalid amount: &f" + amountText
                    + "&c. Use a whole number above 0.");
            return;
        }
        ServerPlayer t = Lotus.playerByName(targetName);
        if (t == null) {
            Lotus.msg(p, "&c✖ Not online: &f" + targetName);
            return;
        }
        if (t.getUUID().equals(p.getUUID())) {
            Lotus.msg(p, "&cYou cannot pay yourself.");
            return;
        }
        Data from = data(p), to = data(t);
        if (from.coins() < amount) {
            Lotus.msg(p, "&cYou need &6" + formatCoins(amount) + " Coins&c, you have &6"
                    + formatCoins(from.coins()) + " Coins&c.");
            return;
        }
        int taxBp = (int) Math.round(Math.max(0, Math.min(90,
                Cfg.dbl("economy.pay.tax-percent", 0.0))) * 100.0);
        long tax = CoinMath.taxFor(amount, taxBp);
        long received = amount - tax;
        if (to.coins() > MAX_BALANCE - received) {
            Lotus.msg(p, "&c✖ " + name(t) + "'s purse is full (&6"
                    + compactCoins(MAX_BALANCE) + "&c cap). Nothing sent.");
            return;
        }
        if (!from.take(amount)) {
            Lotus.msg(p, "&cPayment failed.");
            return;
        }
        to.give(received);
        LAST_PAY.put(p.getUUID(), System.currentTimeMillis());
        Lotus.msg(p, tax > 0
                ? "&a✔ Sent &6" + formatCoins(amount) + " Coins &ato &f"
                        + name(t) + " &7· tax &6" + formatCoins(tax)
                        + " &7· received &6" + formatCoins(received)
                : "&a✔ Sent &6" + formatCoins(amount)
                        + " Coins &ato &f" + name(t) + "&a.");
        Lotus.msg(t, "&a✔ Received &6" + formatCoins(received)
                + " Coins &afrom &f" + name(p) + "&a.");
    }

    private static LiteralArgumentBuilder<CommandSourceStack> levelNode() {
        return levelNode("level");
    }

    private static LiteralArgumentBuilder<CommandSourceStack> levelNode(String literal) {
        return Commands.literal(literal)
                .executes(ctx -> playerOnly(ctx.getSource(),
                        p -> openLevelGui(p, pageForLevel(levelOf(p) + 1))))
                .then(Commands.literal("info")
                        .executes(ctx -> playerOnly(ctx.getSource(), p -> levelInfo(p, p))))
                .then(levelAdminNode())
                .then(Cmd.player()
                        .executes(ctx -> {
                            String target = StringArgumentType.getString(ctx, "player");
                            ServerPlayer self = ctx.getSource().getPlayer();
                            ServerPlayer t = Cmd.resolve(ctx.getSource(), target);
                            if (t == null) {
                                ctx.getSource().sendSystemMessage(Txt.c(
                                        "&cUnknown player: &f" + target + "&c. They must be online."));
                                return 0;
                            }
                            if (self != null && !self.getUUID().equals(t.getUUID())
                                    && !Perm.has(self, Perm.LEVEL_OTHERS)) {
                                Lotus.msg(self, Cfg.msg("no-permission"));
                                return 0;
                            }
                            levelInfo(ctx.getSource(), t);
                            return 1;
                        }));
    }

    private static void levelInfo(ServerPlayer viewer, ServerPlayer t) {
        levelInfo(viewer.createCommandSourceStack(), t);
    }

    private static void levelInfo(CommandSourceStack src, ServerPlayer t) {
        long xp = levelXpOf(t);
        int level = CURVE.levelForXp(xp);
        if (level >= CURVE.getMaxLevel()) {
            src.sendSystemMessage(Txt.c("&d&l✦ Level &b" + level + "&7/"
                    + CURVE.getMaxLevel() + " &6&lMAX &f" + name(t)));
            src.sendSystemMessage(Txt.c("&fShop discount: &a" + discountText(t) + "%"));
            return;
        }
        long into = CURVE.xpIntoLevel(xp);
        long needed = CURVE.xpNeededForLevel(level + 1);
        long percent = needed <= 0 ? 100 : into * 100 / needed;
        String tele = level >= telekinesisUnlockLevel()
                ? "&d✦ Telekinesis &a✔ unlocked"
                : "&d✦ Telekinesis &7unlocks at &bLevel " + telekinesisUnlockLevel();
        src.sendSystemMessage(Txt.c("&d&l✦ Level &b" + level + "&7/" + CURVE.getMaxLevel()
                + " &f" + name(t) + " &7· discount &a" + discountText(t) + "%"));
        src.sendSystemMessage(Txt.c("&fProgress " + progressBar(t) + " &7"
                + formatCoins(into) + "/" + formatCoins(needed) + " XP (" + percent + "%)"));
        src.sendSystemMessage(Txt.c("&fNext &bLevel " + (level + 1) + " &7prize &6"
                + formatCoins(scaledPrize(level + 1)) + " Coins &7· " + tele));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> difficultyNode() {
        return Commands.literal("difficulty")
                .executes(ctx -> {
                    ctx.getSource().sendSystemMessage(Txt.c(
                            "&d&l✦ Difficulty &7(current: &f"
                                    + Cfg.difficulty() + "&7)"));
                    ctx.getSource().sendSystemMessage(Txt.c(
                            "&7Presets: &fsuper-easy easy normal hard custom"
                                    + " &7· op: &e/lotus difficulty <preset>"));
                    return 1;
                })
                .then(Commands.argument("preset", Cmd.wordArg())
                        .suggests(Cmd.list("super-easy", "easy", "normal", "hard", "custom"))
                        .requires(Cmd.adminCheck())
                        .executes(ctx -> {
                            String preset = StringArgumentType.getString(ctx, "preset")
                                    .toLowerCase(java.util.Locale.ROOT);
                            if (!java.util.Set.of("super-easy", "easy", "normal",
                                    "hard", "custom").contains(preset)) {
                                ctx.getSource().sendSystemMessage(Txt.c(
                                        "&c✖ Preset: &fsuper-easy easy normal hard custom"));
                                return 0;
                            }
                            boolean saved = Cfg.setPreset(preset);
                            ctx.getSource().sendSystemMessage(Txt.c(
                                    "&a✔ Difficulty &f" + Cfg.difficulty()
                                    + (saved ? " &7(saved to config.yml)" : " &e(not saved)")));
                            return 1;
                        }));
    }

    /** Branded broadcast: no [Rcon]/[Server] prefix ever. */
    private static LiteralArgumentBuilder<CommandSourceStack> broadcastNode() {
        return Commands.literal("broadcast").requires(Cmd.perm(Perm.ADMIN))
                .executes(ctx -> Cmd.usage(ctx.getSource(),
                        "&e/lotus broadcast &7<message>"))
                .then(Commands.argument("message", Cmd.greedyArg())
                        .executes(ctx -> {
                            String msg = StringArgumentType.getString(ctx, "message");
                            Lotus.broadcast("&d&l✦ LOTUS ✦ &f" + msg);
                            return 1;
                        }));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> levelAdminNode() {
        String[] usage = {"&d&l✦ Level admin",
                "&e/lotus level admin add &7<player> <xp> &7- exact XP, any gamemode",
                "&e/lotus level admin set &7<player> <level 1-" + CURVE.getMaxLevel() + ">",
                "&e/lotus level admin reset &7<player>"};
        LiteralArgumentBuilder<CommandSourceStack> node = Commands.literal("admin")
                .requires(Cmd.perm(Perm.ADMIN))
                .executes(ctx -> Cmd.usage(ctx.getSource(), usage));
        for (String verb : new String[]{"add", "set"}) {
            node.then(Commands.literal(verb)
                    .executes(ctx -> Cmd.usage(ctx.getSource(), usage))
                    .then(Cmd.player()
                            .executes(ctx -> Cmd.usage(ctx.getSource(), usage))
                            .then(Commands.argument("amount", Cmd.longArg(0))
                                    .suggests(Cmd.list("100", "1000", "10000", "100000"))
                                    .executes(ctx -> levelAdmin(ctx.getSource(), verb,
                                            StringArgumentType.getString(ctx, "player"),
                                            LongArgumentType.getLong(ctx, "amount"))))));
        }
        node.then(Commands.literal("reset")
                .executes(ctx -> Cmd.usage(ctx.getSource(), usage))
                .then(Cmd.player().executes(ctx -> levelAdmin(ctx.getSource(), "reset",
                        StringArgumentType.getString(ctx, "player"), 0))));
        return node;
    }

    private static int levelAdmin(CommandSourceStack src, String verb,
                                  String targetName, long amount) {
        if (!Perm.require(src, Perm.ADMIN)) return 0;
        ServerPlayer t = Cmd.requirePlayer(src, targetName);
        if (t == null) return 0;
        Data d = data(t);
        switch (verb) {
            case "add" -> {
                long beforeXp = levelXpOf(t);
                addLevelXp(t, amount, true);
                long gainedXp = levelXpOf(t) - beforeXp;
                long discardedXp = amount - gainedXp;
                src.sendSystemMessage(Txt.c((gainedXp > 0 ? "&a✔ " : "&e⚠ ")
                        + "&f" + name(t) + " Level XP &a+" + formatCoins(gainedXp)
                        + (discardedXp > 0 ? " &7of &f" + formatCoins(amount)
                                + " requested · &e" + formatCoins(discardedXp)
                                + " discarded over Lv" + CURVE.getMaxLevel()
                                + " MAX cap" : "")));
            }
            case "set" -> {
                if (amount < 1 || amount > CURVE.getMaxLevel()) {
                    src.sendSystemMessage(Txt.c("&c✖ Level: &f1-"
                            + CURVE.getMaxLevel()));
                    return 0;
                }
                int old = levelOf(t);
                int claimed = Math.max(
                        (int) d.getLong("level.claimed", 1), old);
                d.setLong("level.xp", CURVE.cumulativeXpForLevel((int) amount));
                d.setLong("level.claimed", Math.max(claimed, (int) amount));
                long prize = 0;
                for (int l = Math.max(claimed + 1, 2); l <= amount; l++)
                    prize += scaledPrize(l);
                if (prize > 0) prize = Lotus.coins(t, prize, "level prize");
                if (amount > old) celebrate(t, old, (int) amount, prize, 0, 0);
            }
            case "reset" -> {
                // Paper parity: claimed mark kept, prizes never
                // pay twice.
                d.setLong("level.claimed", Math.max(
                        (int) d.getLong("level.claimed", 1), levelOf(t)));
                d.setLong("level.xp", 0);
            }
            default -> { return 0; }
        }
        src.sendSystemMessage(Txt.c("&a✔ &f" + name(t) + " Level &b" + levelOf(t)
                + " &7· &f" + formatCoins(levelXpOf(t)) + " XP"));
        return 1;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> ecoNode() {
        LiteralArgumentBuilder<CommandSourceStack> eco = Commands.literal("eco")
                .requires(Cmd.perm(Perm.ADMIN))
                .executes(ctx -> { ctx.getSource().sendSystemMessage(Txt.c(
                        "&7Usage: &e/lotus eco &7<give|take|set> <player> <amount>"
                                + " &7or &e/lotus eco reset &7<player>")); return 1; });
        for (String verb : new String[]{"give", "take", "set"}) {
            eco.then(Commands.literal(verb)
                    .executes(ctx -> Cmd.usage(ctx.getSource(),
                            "&e/lotus eco " + verb + " &7<player> <amount>"))
                    .then(Cmd.player()
                            .executes(ctx -> Cmd.usage(ctx.getSource(),
                                    "&e/lotus eco " + verb + " &7<player> <amount>"))
                            .then(Commands.argument("amount", Cmd.longArg(0))
                                    .suggests(Cmd.list("100", "1000", "10000", "100000"))
                                    .executes(ctx -> eco(ctx.getSource(), verb,
                                            StringArgumentType.getString(ctx, "player"),
                                            LongArgumentType.getLong(ctx, "amount"))))));
        }
        eco.then(Commands.literal("reset")
                .then(Cmd.player()
                        .executes(ctx -> eco(ctx.getSource(), "reset",
                                StringArgumentType.getString(ctx, "player"),
                                Cfg.scaleCoins(Math.max(0,
                                        Cfg.lng("economy.starting-balance",
                                        STARTING_BALANCE)))))));
        return eco;
    }

    private static int eco(CommandSourceStack src, String verb, String targetName, long amount) {
        if (!Perm.require(src, Perm.ADMIN)) return 0;
        ServerPlayer t = Cmd.requirePlayer(src, targetName);
        if (t == null) return 0;
        Data d = data(t);
        switch (verb) {
            case "give" -> {
                long before = d.coins();
                long after = d.give(amount);
                if (after - before < amount) {
                    src.sendSystemMessage(Txt.c("&e⚠ Clamped &f" + name(t) + "&e: asked &6"
                            + formatCoins(amount) + "&e, applied &6" + formatCoins(after - before)
                            + "&e, bal &6" + formatCoins(after) + " Coins &7(max &6"
                            + compactCoins(MAX_BALANCE) + "&7)"));
                    return 1;
                }
            }
            case "take" -> d.setLong("coins", Math.max(0, d.coins() - amount));
            case "set" -> d.setLong("coins", CoinMath.clampedSetAmount(amount, MAX_BALANCE));
            case "reset" -> d.setLong("coins", STARTING_BALANCE);
            default -> { return 0; }
        }
        src.sendSystemMessage(Txt.c("&a✔ &f" + name(t) + " &7balance: &6"
                + formatCoins(d.coins()) + " Coins"));
        return 1;
    }

    private static void help(CommandSourceStack src) {
        if (!Cfg.feat("commands") && src.getPlayer() != null
                && !Perm.has(src.getPlayer(), Perm.ADMIN)) {
            src.sendSystemMessage(Txt.c(Cfg.msg("feature-disabled")));
            return;
        }
        List<String> lines = new ArrayList<>();
        lines.add("&d&l✦ Lotus commands &7- &e/lotus <command> &7(short aliases work too)");
        lines.add("&a&lPlay");
        lines.add("&e/lotus menu &7· &e/lotus level &7· &e/lotus skills &7· &e/lotus quests");
        lines.add("&e/lotus jobs &7· &e/lotus daily &7· &e/lotus streak &7· &e/lotus rules");
        lines.add("&a&lCoins");
        lines.add("&e/bal &7· &e/lotus pay &7<player> <amount> &7· &e/shop &7· &e/sell &7· &e/sellall &7· &e/worth");
        if (Lotus.has("lotuschance"))
            lines.add("&e/crate &7· &e/gamble &7- keys, crates, gambling");
        if (Lotus.has("lotusshop"))
            lines.add("&e/lotus perks &7· &e/lotus backpack");
        if (Lotus.has("lotusenchants")) lines.add("&e/lotus enchants &7- custom enchants");
        if (Lotus.has("lotuspets")) lines.add("&e/lotus pets &7- buy/call/dismiss");
        if (Lotus.has("lotusworld")) {
            lines.add("&a&lWorld");
            lines.add("&e/lotus rtp &7· &e/lotus home &7· &e/lotus sethome &7· &e/lotus back");
            lines.add("&e/lotus lobby &7· &e/lotus spawn &7· &e/lotus tpa &7<player>");
            lines.add("&e/lotus claim &7<pos1|pos2|buy|info|list|remove>");
            lines.add("&e/lotus sidebar &7<on|off> &7· &e/lotus rank &7<player>");
            lines.add("&e/lotus boss &7- summon boss, pool split by damage");
        }
        lines.add("&e/lotus telekinesis &7· &e/lotus magnet &7· &e/lotus xpfb &7· &e/lotus version");
        if (admin(src)) {
            lines.add("&c&lAdmin");
            lines.add("&e/lotus eco &7<give|take|set|reset> <player> [amount]");
            lines.add("&e/lotus admin &7· &e/lotus setup &7· &e/lotus preset &7<profile> &7· &e/lotus features");
            lines.add("&e/lotus reload &7· &e/lotus difficulty &7<preset> &7· &e/lotus lobby setup");
            lines.add("&e/lotus skills admin add &7<player> <skill> <xp>");
            lines.add("&e/lotus skills admin set &7<player> <skill> <level> &7· reset · key give");
            lines.add("&e/lotus level admin &7<add|set|reset> <player> [amount]");
            lines.add("&e/lotus rank &7<player> <rank> &7· &e/lotus broadcast &7<message>");
            lines.add("&7Names are case-insensitive. Tab completes players/skills.");
        }
        lines.forEach(l -> src.sendSystemMessage(Txt.c(l)));
    }

    private static void version(CommandSourceStack src) {
        List<String> ids = new ArrayList<>();
        Lotus.MODULES.forEach(m -> ids.add(m.id()));
        src.sendSystemMessage(Txt.c("&d&l✦ LotusCore &7(" + Lotus.platform + ")"));
        src.sendSystemMessage(Txt.c("&fCurrency: &6Coins &7· purse cap &6"
                + compactCoins(MAX_BALANCE) + " &7· Level cap &b" + CURVE.getMaxLevel()));
        src.sendSystemMessage(Txt.c("&fModules: &7" + String.join(", ", ids)));
        src.sendSystemMessage(Txt.c("&fProfile: &a" + Cfg.get("profile.current", "custom")
                + " &7· difficulty &f" + Cfg.difficulty()));
    }

    // ---------- menu hub GUI ----------

    // Menu cards come from the shared Paper table (MenuLayout,
    // compile-included): same slots/names/lore/locked standard on
    // Paper, Fabric and NeoForge. Level (slot 13 centre) is Core's own
    // and rendered separately below with live progress.
    private static String moduleId(String module) {
        return PROFILE_MODULE_IDS.getOrDefault(module,
                module.toLowerCase(java.util.Locale.ROOT));
    }

    public static void openMenu(ServerPlayer p) {
        if (!Perm.require(p, Perm.USE)) return;
        if (!Cfg.feat("menu")) { Lotus.msg(p, Cfg.msg("feature-disabled")); return; }
        long xp = levelXpOf(p);
        int level = CURVE.levelForXp(xp);
        boolean max = level >= CURVE.getMaxLevel();
        long into = CURVE.xpIntoLevel(xp);
        long needed = max ? 0 : CURVE.xpNeededForLevel(level + 1);
        Gui gui = new Gui(6, "&d&l✦ Lotus Menu ✦").key("menu").label("Menu")
                .reopen(() -> openMenu(p));
        long cum = CURVE.cumulativeXpForLevel(level);
        gui.frame("player_head", "&f&l" + name(p),
                MenuLayout.profileLore(Integer.toString(level),
                        Integer.toString(CURVE.getMaxLevel()),
                        progressBar(p),
                        formatCoins(max ? cum : into),
                        formatCoins(max ? cum : needed))
                        .toArray(new String[0]));
        gui.set(45, It.make("purple_stained_glass_pane", 1, " ")); // root: no Back
        for (MenuLayout.Card card : MenuLayout.CARDS) {
            if ("level".equals(card.id)) continue;
            if (!Lotus.has(moduleId(card.module))) {
                gui.set(card.slot, It.make(
                        MenuLayout.LOCKED_MATERIAL.toLowerCase(
                                java.util.Locale.ROOT), 1,
                        MenuLayout.lockedName(Txt.strip(card.name)),
                        MenuLayout.lockedLore(card.desc, card.module,
                                "mods").toArray(new String[0])));
                continue;
            }
            gui.set(card.slot, It.make(
                    card.material.toLowerCase(java.util.Locale.ROOT), 1,
                    card.name,
                    card.defaultLore().toArray(new String[0])));
        }
        // Level centrepiece (slot 13): glint, count = level,
        // shared SkyBlock lore template (Paper-identical).
        MenuLayout.Card levelCard = MenuLayout.cardById("level");
        gui.set(MenuLayout.LEVEL_SLOT, It.glint(It.make("nether_star",
                MenuLayout.levelCount(level),
                "&d&l✦ Level &b" + level,
                (max ? MenuLayout.levelMaxLore(discountText(p),
                        "&e▶ Click: Level roadmap")
                     : MenuLayout.levelLore(levelCard.desc,
                        Integer.toString(level + 1),
                        formatCoins(scaledPrize(level + 1)),
                        "Coins", discountText(p), levelCard.action))
                        .toArray(new String[0]))));
        gui.set(38, It.make("gold_block", 1, "&6&lPurse",
                MenuLayout.purseLore(formatCoins(coinsOf(p)),
                        "Coins").toArray(new String[0])));
        // Commands, not a second Level card: Level is card 13 only,
        // profile header is info, not a button.
        if (Lotus.has("lotusworld")) {
            gui.set(40, It.make("command_block", 1, "&d&lCommands",
                    MenuLayout.commandsLore()
                            .toArray(new String[0])));
        } else {
            gui.set(40, It.make("gray_dye", 1,
                    MenuLayout.lockedName("Commands"),
                    MenuLayout.lockedLore(
                            "Every Lotus command, grouped.",
                            "LotusWorld", "mods").toArray(new String[0])));
        }
        var diff = Cfg.difficulty();
        gui.set(42, It.make("iron_sword", 1,
                "&c&lDifficulty: &f" + diff.preset,
                MenuLayout.difficultyLore(
                        io.github.ik4w4.lotus.core.api.Difficulty
                                .format(diff.skillXp),
                        io.github.ik4w4.lotus.core.api.Difficulty
                                .format(diff.levelXp),
                        io.github.ik4w4.lotus.core.api.Difficulty
                                .format(diff.coins),
                        io.github.ik4w4.lotus.core.api.Difficulty
                                .format(diff.shopPrice),
                        io.github.ik4w4.lotus.core.api.Difficulty
                                .format(diff.claimCost))
                        .toArray(new String[0])));
        gui.onClick((player, slot, shift, right) -> {
            if (slot == MenuLayout.LEVEL_SLOT) {
                openLevelGui(player, pageForLevel(levelOf(player) + 1));
                return;
            }
            if (slot == 40) {
                if (!Lotus.has("lotusworld")) {
                    player.playSound(
                            net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BASS.value(),
                            0.7f, 0.6f);
                    Lotus.msg(player, MenuLayout.lockedMessage(
                            "Commands", "LotusWorld", "mods"));
                    return;
                }
                dispatch(player, "lotus commands");
                return;
            }
            if (slot == 38) {
                Lotus.msg(player, "&fPurse: &6" + formatCoins(coinsOf(player)) + " Coins");
                return;
            }
            if (slot == 42) {
                Lotus.msg(player, "&d&l✦ Difficulty &7(current: &f"
                        + Cfg.difficulty() + "&7)");
                return;
            }
            for (MenuLayout.Card card : MenuLayout.CARDS) {
                if (card.slot != slot || "level".equals(card.id)) continue;
                if (!Lotus.has(moduleId(card.module))) {
                    player.playSound(
                            net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BASS.value(),
                            0.7f, 0.6f);
                    Lotus.msg(player, MenuLayout.lockedMessage(
                            Txt.strip(card.name), card.module, "mods"));
                    return;
                }
                dispatch(player, "lotus " + card.command);
                return;
            }
        });
        gui.open(p);
    }

    static void dispatch(ServerPlayer p, String command) {
        if (Lotus.server != null) {
            Lotus.server.getCommands()
                    .performPrefixedCommand(p.createCommandSourceStack(), command);
        }
    }

    // ---------- setup wizard / presets / features / admin hub ----------
    // Profile definitions are the Paper ServerProfile table itself
    // (compile-included neutral source), mapped onto the single mod
    // config: features.<name>, with gui disambiguated per module.
    static final java.util.Map<String, String> PROFILE_MODULE_IDS =
            java.util.Map.of("LotusCore", "lotuscore", "LotusSkills",
                    "lotusskills", "LotusShop", "lotusshop", "LotusWorld",
                    "lotusworld", "LotusEnchants", "lotusenchants",
                    "LotusChance", "lotuschance", "LotusPets", "lotuspets");
    static String featureKey(String module, String feature) {
        if (feature.equals("gui"))
            return module.equals("LotusEnchants") ? "enchants-gui" : "skills-gui";
        if (module.equals("LotusEnchants") && feature.equals("effects"))
            return "enchants-effects";
        return feature;
    }
    /** Every toggleable feature, module -> mod feature keys. */
    static final java.util.Map<String, List<String>> FEATURES =
            new java.util.LinkedHashMap<>();
    static {
        FEATURES.put("core", List.of("menu", "balance", "pay", "level"));
        FEATURES.put("skills", List.of("quests", "jobs", "telekinesis",
                "magnet", "streak", "xpfb", "skills-gui"));
        FEATURES.put("shop", List.of("shop", "sellall", "mobmoney",
                "perks", "backpack"));
        FEATURES.put("world", List.of("lobby", "npc", "claim", "rtp",
                "homes", "back", "tpa", "chat", "tab", "sidebar",
                "daily", "rules", "commands", "starter-kit", "welcome",
                "death-messages", "boss"));
        FEATURES.put("enchants", List.of("enchants-gui",
                "enchants-effects", "anvil", "grindstone", "books", "list"));
        FEATURES.put("chance", List.of("crate", "gamble"));
        FEATURES.put("pets", List.of("pets"));
    }
    /** Feature rows {module display name, feature}, Paper order. */
    static List<String[]> allFeatureRows() {
        java.util.Map<String, String> names = java.util.Map.of(
                "core", "LotusCore", "skills", "LotusSkills",
                "shop", "LotusShop", "world", "LotusWorld",
                "enchants", "LotusEnchants", "chance", "LotusChance",
                "pets", "LotusPets");
        List<String[]> out = new ArrayList<>();
        FEATURES.forEach((mod, feats) -> feats.forEach(f ->
                out.add(new String[]{names.get(mod), f})));
        return out;
    }
    /** Apply a Paper server profile. Returns {toggles, modules} or null. */
    static int[] applyProfile(io.github.ik4w4.lotus.core.api.ServerProfile profile) {
        java.util.Map<String, String> writes = new java.util.LinkedHashMap<>();
        writes.put("profile.current", profile.id);
        writes.put("setup.completed", "true");
        if (profile.difficulty != null)
            writes.put("difficulty.preset", profile.difficulty);
        int toggles = 0, modules = 0;
        for (var e : profile.features.entrySet()) {
            if (Lotus.has(PROFILE_MODULE_IDS.getOrDefault(e.getKey(), "")))
                modules++;
            for (var f : e.getValue().entrySet()) {
                writes.put("features." + featureKey(e.getKey(), f.getKey()),
                        f.getValue().toString());
                toggles++;
            }
        }
        if (profile.features.isEmpty()) modules = 1; // custom: label only
        return Cfg.setAll(writes) ? new int[]{toggles, modules} : null;
    }
    static List<String> skippedModules(
            io.github.ik4w4.lotus.core.api.ServerProfile profile) {
        List<String> out = new ArrayList<>();
        for (String m : profile.features.keySet())
            if (!Lotus.has(PROFILE_MODULE_IDS.getOrDefault(m, ""))) out.add(m);
        return out;
    }
    static void reportProfile(CommandSourceStack src,
            io.github.ik4w4.lotus.core.api.ServerProfile profile, int[] r) {
        if (r == null) {
            src.sendSystemMessage(Txt.c(Cfg.msg("preset-failed",
                    "preset", profile.id)));
            return;
        }
        src.sendSystemMessage(Txt.c(Cfg.msg("preset-applied",
                "preset", profile.displayName,
                "toggles", Integer.toString(r[0]),
                "modules", Integer.toString(r[1]))));
        List<String> skipped = skippedModules(profile);
        if (!skipped.isEmpty())
            src.sendSystemMessage(Txt.c("&7Skipped (not installed): &f"
                    + String.join(", ", skipped)
                    + "&7. Toggles saved, ready when installed."));
    }
    private static LiteralArgumentBuilder<CommandSourceStack> setupNode() {
        return Commands.literal("setup").requires(Cmd.perm(Perm.ADMIN))
                .executes(ctx -> {
                    if (!Perm.require(ctx.getSource(), Perm.ADMIN)) return 0;
                    return playerOnly(ctx.getSource(), CoreModule::openSetup);
                });
    }
    private static LiteralArgumentBuilder<CommandSourceStack> presetNode() {
        return Commands.literal("preset").requires(Cmd.perm(Perm.ADMIN))
                .executes(ctx -> {
                    if (!Perm.require(ctx.getSource(), Perm.ADMIN)) return 0;
                    String current = Cfg.get("profile.current", "custom");
                    ctx.getSource().sendSystemMessage(Txt.c(
                            "&d&l✦ Server profile &7(current: &f" + current + "&7)"));
                    for (var p : io.github.ik4w4.lotus.core.api.ServerProfile.ALL)
                        ctx.getSource().sendSystemMessage(Txt.c("&f" + p.id
                                + " &7- " + p.description
                                + (p.id.equals(current) ? " &a(current)" : "")));
                    ctx.getSource().sendSystemMessage(Txt.c(
                            "&7Usage: &e/lotus preset &7[casual|skyblock|hardcore|minimal|custom]"
                                    + " &7or &e/lotus setup"));
                    return 1;
                })
                .then(Cmd.word("profile", "casual", "skyblock", "hardcore",
                        "minimal", "custom")
                        .executes(ctx -> {
                            if (!Perm.require(ctx.getSource(), Perm.ADMIN)) return 0;
                            String id = StringArgumentType.getString(ctx, "profile");
                            var profile = io.github.ik4w4.lotus.core.api
                                    .ServerProfile.byId(id);
                            if (profile == null) {
                                ctx.getSource().sendSystemMessage(Txt.c(
                                        Cfg.msg("preset-invalid", "input", id)));
                                return 0;
                            }
                            reportProfile(ctx.getSource(), profile,
                                    applyProfile(profile));
                            return 1;
                        }));
    }
    private static LiteralArgumentBuilder<CommandSourceStack> featuresNode() {
        return Commands.literal("features").requires(Cmd.perm(Perm.ADMIN))
                .executes(ctx -> {
                    if (!Perm.require(ctx.getSource(), Perm.ADMIN)) return 0;
                    ServerPlayer p = ctx.getSource().getPlayer();
                    if (p != null) { openFeatures(p, 0); return 1; }
                    FEATURES.forEach((mod, feats) -> {
                        ctx.getSource().sendSystemMessage(Txt.c(
                                "&d&l✦ " + mod + " features"));
                        feats.forEach(f -> ctx.getSource().sendSystemMessage(
                                Txt.c("&f" + f + "&7: "
                                        + (Cfg.feat(f) ? "&aON" : "&cOFF"))));
                    });
                    return 1;
                })
                .then(Cmd.word("module", "core", "skills", "shop", "world",
                        "enchants", "chance", "pets")
                        .executes(ctx -> {
                            if (!Perm.require(ctx.getSource(), Perm.ADMIN)) return 0;
                            String mod = StringArgumentType.getString(ctx, "module")
                                    .toLowerCase(java.util.Locale.ROOT);
                            List<String> feats = FEATURES.get(mod);
                            if (feats == null) {
                                ctx.getSource().sendSystemMessage(Txt.c(
                                        "&c✖ Module: &fcore skills shop world enchants chance pets"));
                                return 0;
                            }
                            ctx.getSource().sendSystemMessage(Txt.c(
                                    "&d&l✦ " + mod + " features"));
                            feats.forEach(f -> ctx.getSource().sendSystemMessage(
                                    Txt.c("&f" + f + "&7: "
                                            + (Cfg.feat(f) ? "&aON" : "&cOFF"))));
                            return 1;
                        })
                        .then(Cmd.word("feature")
                                .then(Cmd.word("state", "on", "off")
                                        .executes(ctx -> {
                                            if (!Perm.require(ctx.getSource(), Perm.ADMIN))
                                                return 0;
                                            String mod = StringArgumentType
                                                    .getString(ctx, "module")
                                                    .toLowerCase(java.util.Locale.ROOT);
                                            String feat = StringArgumentType
                                                    .getString(ctx, "feature")
                                                    .toLowerCase(java.util.Locale.ROOT);
                                            boolean on = StringArgumentType
                                                    .getString(ctx, "state")
                                                    .equalsIgnoreCase("on");
                                            List<String> feats = FEATURES.get(mod);
                                            if (feats == null || !feats.contains(feat)) {
                                                ctx.getSource().sendSystemMessage(Txt.c(
                                                        "&c✖ No feature &f" + feat
                                                                + " &cin &f" + mod));
                                                return 0;
                                            }
                                            java.util.Map<String, String> w =
                                                    new java.util.LinkedHashMap<>();
                                            w.put("features." + feat, Boolean.toString(on));
                                            w.put("profile.current", "custom");
                                            boolean ok = Cfg.setAll(w);
                                            ctx.getSource().sendSystemMessage(Txt.c(ok
                                                    ? Cfg.msg("features-set", "feature", feat,
                                                            "state", on ? "&aON" : "&cOFF")
                                                    : "&c✖ Could not save config."));
                                            return ok ? 1 : 0;
                                        }))));
    }
    private static LiteralArgumentBuilder<CommandSourceStack> configNode() {
        return Commands.literal("config").requires(Cmd.perm(Perm.ADMIN))
                .executes(ctx -> Cmd.usage(ctx.getSource(),
                        "&7Usage: &e/lotus config &7<get|set> <path> [value]",
                        "&7Example: &e/lotus config set lobby.protection-radius 48"))
                .then(Commands.literal("get")
                        .then(Commands.argument("path", Cmd.greedyArg())
                                .executes(ctx -> {
                                    if (!Perm.require(ctx.getSource(), Perm.ADMIN))
                                        return 0;
                                    String path = StringArgumentType
                                            .getString(ctx, "path").trim();
                                    String v = Cfg.get(path, null);
                                    ctx.getSource().sendSystemMessage(Txt.c(v == null
                                            ? "&7" + path + " &7not in file (default applies)"
                                            : "&7" + path + " &7= &f" + v));
                                    return 1;
                                })))
                .then(Commands.literal("set")
                        .then(Cmd.word("path")
                                .then(Commands.argument("value", Cmd.greedyArg())
                                        .executes(ctx -> {
                                            if (!Perm.require(ctx.getSource(), Perm.ADMIN))
                                                return 0;
                                            String path = StringArgumentType
                                                    .getString(ctx, "path").trim();
                                            String value = StringArgumentType
                                                    .getString(ctx, "value").trim();
                                            boolean ok = Cfg.set(path, value);
                                            ctx.getSource().sendSystemMessage(Txt.c(ok
                                                    ? "&a✔ &7" + path + " &7= &f"
                                                            + Cfg.get(path, value)
                                                    : "&c✖ Could not save config."));
                                            return ok ? 1 : 0;
                                        }))));
    }
    private static LiteralArgumentBuilder<CommandSourceStack> playerNode() {
        return Commands.literal("player").requires(Cmd.perm(Perm.ADMIN))
                .executes(ctx -> Cmd.usage(ctx.getSource(),
                        "&7Usage: &e/lotus player &7<name> [info]"))
                .then(Cmd.player()
                        .executes(ctx -> {
                            if (!Perm.require(ctx.getSource(), Perm.ADMIN)) return 0;
                            ServerPlayer t = Cmd.requirePlayer(ctx.getSource(),
                                    StringArgumentType.getString(ctx, "player"));
                            if (t == null) return 0;
                            Data d = data(t);
                            ctx.getSource().sendSystemMessage(Txt.c(
                                    "&d&l✦ &f" + name(t) + " &7· Level &b" + levelOf(t)
                                            + " &7· purse &6" + formatCoins(coinsOf(t))
                                            + " Coins &7· discount &a" + discountText(t) + "%"));
                            ctx.getSource().sendSystemMessage(Txt.c(
                                    "&7Rank &f" + (java.util.Set.of("owner","admin","vip","friend","member","guest")
                                            .contains(d.get("rank", "")) ? d.get("rank", "")
                                            : Lotus.isOp(t) ? "admin" : "guest")
                                            + " &7· op &f" + Lotus.isOp(t)
                                            + " &7· difficulty &f" + Cfg.difficulty().preset
                                            + " &7· profile &f"
                                            + Cfg.get("profile.current", "custom")));
                            return 1;
                        })
                        .then(Commands.literal("info")
                                .executes(ctx -> {
                                    if (!Perm.require(ctx.getSource(), Perm.ADMIN))
                                        return 0;
                                    ServerPlayer t = Cmd.requirePlayer(ctx.getSource(),
                                            StringArgumentType.getString(ctx, "player"));
                                    if (t == null) return 0;
                                    levelInfo(ctx.getSource(), t);
                                    return 1;
                                })));
    }
    /** Setup wizard: profile cards + difficulty + feature toggles. */
    public static void openSetup(ServerPlayer p) {
        if (!Perm.require(p, Perm.ADMIN)) return;
        String current = Cfg.get("profile.current", "custom");
        Gui g = new Gui(6, "&d&l✦ Lotus Setup ✦").key("setup").label("Setup")
                .reopen(() -> openSetup(p))
                .frame("enchanted_book", "&d&l✦ Lotus Setup ✦",
                        MenuLayout.setupHeaderLore(current)
                                .toArray(new String[0]))
                .back("Menu", () -> openMenu(p));
        String[] mats = {"green_bed", "nether_star", "wither_skeleton_skull",
                "feather", "crafting_table"};
        String[] colors = {"&a", "&d", "&c", "&f", "&e"};
        int[] slots = Gui.spaced(5);
        var all = io.github.ik4w4.lotus.core.api.ServerProfile.ALL;
        for (int i = 0; i < all.length; i++) {
            var profile = all[i];
            boolean active = profile.id.equals(current);
            // Exact count: systems on installed modules only.
            int systems = 0;
            for (var e : profile.features.entrySet())
                if (Lotus.has(moduleId(e.getKey())))
                    systems += e.getValue().size();
            var card = It.make(mats[i], 1,
                    colors[i] + "&l" + profile.displayName,
                    MenuLayout.profileCardLore(
                            profile.descriptionLines(),
                            profile.difficulty,
                            profile.toggleCount() == 0
                                    ? -1 : systems,
                            active).toArray(new String[0]));
            if (active) It.glint(card);
            g.set(slots[i], card);
        }
        g.set(38, It.make("iron_sword", 1, "&e&lDifficulty: &f"
                        + Cfg.difficulty().preset,
                MenuLayout.setupDifficultyLore(
                        Cfg.difficulty().preset)
                        .toArray(new String[0])));
        g.set(40, It.make("redstone_torch", 1, "&e&lFeature Toggles",
                MenuLayout.featureTogglesCardLore()
                        .toArray(new String[0])));
        g.set(49, It.make("book", 1, "&e&lLegend",
                MenuLayout.setupLegendLore()
                        .toArray(new String[0])));
        g.set(42, It.make("command_block", 1, "&c&lAdmin Hub",
                MenuLayout.adminHubCardLore()
                        .toArray(new String[0])));
        g.onClick((pl, slot, shift, right) -> {
            if (slot == 45) { openMenu(pl); return; }
            if (slot == 38) { cycleDifficulty(pl, right ? -1 : 1); openSetup(pl); return; }
            if (slot == 40) { openFeatures(pl, 0); return; }
            if (slot == 42) { openAdminHub(pl); return; }
            for (int i = 0; i < all.length; i++) {
                if (slot != slots[i]) continue;
                if (!Perm.require(pl, Perm.ADMIN)) { pl.closeContainer(); return; }
                if (all[i].id.equals(Cfg.get("profile.current", "custom"))) return;
                int[] r = applyProfile(all[i]);
                pl.closeContainer();
                reportProfile(pl.createCommandSourceStack(), all[i], r);
                if (r != null) pl.playSound(
                        net.minecraft.sounds.SoundEvents.PLAYER_LEVELUP,
                        0.7f, 1.2f);
                return;
            }
        });
        g.open(p);
    }
    static void cycleDifficulty(ServerPlayer p, int step) {
        String[] presets = {"super-easy", "easy", "normal", "hard", "custom"};
        String cur = Cfg.get("difficulty.preset", "normal");
        int idx = java.util.Arrays.asList(presets).indexOf(cur);
        if (idx < 0) idx = 2;
        String next = presets[Math.floorMod(idx + step, presets.length)];
        java.util.Map<String, String> w = new java.util.LinkedHashMap<>();
        w.put("difficulty.preset", next);
        w.put("profile.current", "custom");
        Cfg.setAll(w);
        Lotus.msg(p, "&a✔ Difficulty &f" + Cfg.difficulty());
    }
    /** Feature toggle GUI, paginated (Prev 47 / Page 49 / Next 51). */
    public static void openFeatures(ServerPlayer p, int page) {
        if (!Perm.require(p, Perm.ADMIN)) return;
        List<String[]> feats = allFeatureRows();
        int per = 28, pages = Math.max(1, (feats.size() + per - 1) / per);
        page = Math.max(0, Math.min(page, pages - 1));
        final int pg = page;
        Gui g = new Gui(6, "&d&l✦ Feature Toggles ✦").key("features")
                .label("Features").reopen(() -> openFeatures(p, pg))
                .frame("redstone_torch", "&d&l✦ Feature Toggles ✦",
                        MenuLayout.featuresHeaderLore(
                                Cfg.get("profile.current", "custom"))
                                .toArray(new String[0]))
                .back("Setup", () -> openSetup(p));
        int[] slots = Gui.grid(Math.min(per, feats.size() - pg * per));
        for (int i = 0; i < slots.length; i++) {
            String[] row = feats.get(pg * per + i);
            boolean on = Cfg.feat(row[1]);
            g.set(slots[i], It.make(on ? "lime_dye" : "gray_dye", 1,
                    (on ? "&a&l" : "&c&l") + row[1],
                    MenuLayout.featureLore(row[0], on)
                            .toArray(new String[0])));
        }
        g.page(pg, pages);
        g.onClick((pl, slot, shift, right) -> {
            if (slot == 45) { openSetup(pl); return; }
            if (slot == 47 && pg > 0) { openFeatures(pl, pg - 1); return; }
            if (slot == 51 && pg < pages - 1) { openFeatures(pl, pg + 1); return; }
            for (int i = 0; i < slots.length; i++) {
                if (slot != slots[i]) continue;
                String f = feats.get(pg * per + i)[1];
                java.util.Map<String, String> w = new java.util.LinkedHashMap<>();
                w.put("features." + f, Boolean.toString(!Cfg.feat(f)));
                w.put("profile.current", "custom");
                Cfg.setAll(w);
                Lotus.msg(pl, Cfg.msg("features-set", "feature", f,
                        "state", Cfg.feat(f) ? "&aON" : "&cOFF"));
                openFeatures(pl, pg);
                return;
            }
        });
        g.open(p);
    }
    /** Admin hub GUI: every admin branch in one place. */
    public static void openAdminHub(ServerPlayer p) {
        if (!Perm.require(p, Perm.ADMIN)) return;
        String[][] cards = MenuLayout.ADMIN_CARDS;
        Gui g = new Gui(6, "&c&l✦ Lotus Admin ✦").key("admin-hub").label("Admin")
                .reopen(() -> openAdminHub(p))
                .frame("command_block", "&c&l✦ Lotus Admin ✦",
                        MenuLayout.adminHeaderLore(
                                Cfg.get("profile.current", "custom"),
                                Cfg.difficulty().preset)
                                .toArray(new String[0]))
                .back("Menu", () -> openMenu(p));
        int[] slots = Gui.grid(cards.length);
        for (int i = 0; i < cards.length; i++)
            g.set(slots[i], It.make(cards[i][0].toLowerCase(
                            java.util.Locale.ROOT), 1,
                    cards[i][1], MenuLayout.adminCardLore(cards[i])
                            .toArray(new String[0])));
        g.onClick((pl, slot, shift, right) -> {
            if (slot == 45) { openMenu(pl); return; }
            for (int i = 0; i < cards.length; i++)
                if (slot == slots[i]) { dispatch(pl, cards[i][2]); return; }
        });
        g.open(p);
    }

    // ---------- level roadmap GUI ----------

    static int pages() { return (CURVE.getMaxLevel() - 2) / 21 + 1; }
    static int pageForLevel(int level) {
        return Math.max(0, Math.min(pages() - 1, (Math.max(2, level) - 2) / 21));
    }

    public static void openLevelGui(ServerPlayer p, int page) {
        if (!Perm.require(p, Perm.USE)) return;
        if (!Cfg.feat("level")) { Lotus.msg(p, Cfg.msg("feature-disabled")); return; }
        page = Math.max(0, Math.min(pages() - 1, page));
        long xp = levelXpOf(p);
        int level = CURVE.levelForXp(xp);
        boolean max = level >= CURVE.getMaxLevel();
        long into = CURVE.xpIntoLevel(xp);
        long needed = max ? 0 : CURVE.xpNeededForLevel(level + 1);
        final int currentPage = page;
        Gui gui = new Gui(6, "&d&l✦ Level Roadmap &7(Page " + (page + 1) + "/" + pages() + ")")
                .key("level-roadmap").label("Level")
                .reopen(() -> openLevelGui(p, currentPage));
        gui.frame("enchanted_book", "&d&l✦ Level " + level + " &7/ " + CURVE.getMaxLevel(),
                (max ? MenuLayout.roadmapHeaderMaxLore(
                                formatCoins(coinsOf(p)),
                                discountText(p))
                     : MenuLayout.roadmapHeaderLore(progressBar(p),
                                formatCoins(into),
                                formatCoins(needed),
                                formatCoins(coinsOf(p)),
                                discountText(p),
                                formatCoins(scaledPrize(level + 1)),
                                "Coins")).toArray(new String[0]));
        gui.back("Menu", () -> openMenu(p));
        int start = 2 + page * 21;
        for (int i = 0; i < 21; i++) {
            int l = start + i;
            if (l > CURVE.getMaxLevel()) break;
            int slot = 10 + (i / 7) * 9 + (i % 7);
            boolean claimed = l <= level;
            boolean next = l == level + 1;
            // Paper parity: milestone = every 10th / max level;
            // bonus line only where a bonus exists.
            boolean milestone = l % 10 == 0 || l == CURVE.getMaxLevel();
            long bonus = Cfg.scaleCoins(CURVE.milestoneBonusForLevel(l));
            String mat = milestone
                    ? (claimed ? "emerald_block" : "nether_star")
                    : claimed ? "emerald" : next ? "gold_block" : "coal";
            List<String> lore = MenuLayout.roadmapLevelLore(
                    formatCoins(scaledPrize(l)), "Coins",
                    bonus > 0 ? formatCoins(bonus) : null,
                    trim(CURVE.discountPercentForLevel(l)),
                    formatCoins(CURVE.cumulativeXpForLevel(l)),
                    l == telekinesisUnlockLevel(),
                    claimed ? "&a&l✔ CLAIMED"
                            : next ? "&6&l▶ NEXT PRIZE"
                            : "&c&l✖ LOCKED");
            gui.set(slot, It.make(mat, MenuLayout.levelCount(l),
                    MenuLayout.roadmapLevelName(l, claimed
                            ? "claimed" : next ? "next" : "locked"),
                    lore.toArray(new String[0])));
        }
        // Legend row = Paper slots 37/39/41/43.
        gui.set(37, It.make("emerald", 1, "&a&l✔ CLAIMED",
                MenuLayout.legendClaimedLore()
                        .toArray(new String[0])));
        gui.set(39, It.glint(It.make("gold_block", 1, "&6&l▶ NEXT PRIZE",
                MenuLayout.legendNextLore()
                        .toArray(new String[0]))));
        gui.set(41, It.make("coal", 1, "&c&l✖ LOCKED",
                MenuLayout.legendLockedLore()
                        .toArray(new String[0])));
        gui.set(43, It.make("nether_star", 1, "&d&l✦ MILESTONE",
                MenuLayout.legendMilestoneLore()
                        .toArray(new String[0])));
        gui.page(page, pages());
        final int current = page;
        gui.onClick((player, slot, shift, right) -> {
            if (slot == 45) openMenu(player);
            else if (slot == 47 && current > 0) openLevelGui(player, current - 1);
            else if (slot == 51 && current < pages() - 1) openLevelGui(player, current + 1);
        });
        gui.open(p);
    }

    private static String trim(double v) {
        return v == Math.floor(v) ? Long.toString((long) v)
                : String.format(java.util.Locale.ROOT, "%.2f", v)
                        .replaceAll("0+$", "").replaceAll("\\.$", "");
    }
}
