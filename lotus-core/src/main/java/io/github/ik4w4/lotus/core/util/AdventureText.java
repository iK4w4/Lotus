package io.github.ik4w4.lotus.core.util;

import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

/**
 * Tier text adapter: Adventure {@code Component} on Modern, legacy
 * section-sign text on Classic (docs/PLATFORM-EVALUATION.md).
 *
 * Every input line is already legacy text ({@code §} codes, including
 * the {@code §x} hex sequence {@link Text#color} emits). On a Modern
 * server (Minecraft 1.20.5+, the Modern tier floor) whose runtime
 * actually carries Adventure (Paper does; Spigot does not), the line
 * is deserialized with Adventure's legacy-section serializer and sent
 * as a Component through {@code Audience}. Everywhere else - Classic
 * servers (even Paper 1.16.5-1.20.4, which bundles an older
 * Adventure), Spigot, or any reflection failure - the exact legacy
 * call the code made before this adapter existed runs instead, so
 * Classic output stays byte-identical.
 *
 * No compile-time Adventure dependency: shared sources still compile
 * against the 1.16.5 API at Java 8, and no {@code net.kyori} type
 * appears in any signature (components travel as {@link Object}).
 * Detection runs once, lazily; a failed Adventure send disables the
 * Adventure path for the rest of the run (warned once) and that line
 * still goes out through the legacy path.
 */
public final class AdventureText {

    private AdventureText() {
    }

    /**
     * Normalize at the adapter boundary: callers pass legacy text,
     * but a raw '&' code that slipped through (hardcoded GUI name,
     * config line) must never reach a player literally. Text.color
     * is idempotent on section-sign text.
     */
    public static String normalize(String line) {
        return Text.color(line == null ? "" : line);
    }

    /** Resolved Adventure entry points; all-or-nothing. */
    private static final class Holder {
        Class<?> audienceClass;
        Object legacySerializer;
        Method deserialize;
        Method audienceSendMessage;
        Method audienceSendActionBar;
        Method audienceShowTitle;
        Method titleCreate;
        Method titleTimesCreate;
        /** Server.broadcast(Component), or null to use Audience. */
        Method serverBroadcast;
    }

    /** Null until first use; empty holder = Adventure unusable. */
    private static volatile Holder holder;
    private static final AtomicBoolean warned = new AtomicBoolean(false);

    /**
     * True when this server is Modern (1.20.5+) AND Adventure is
     * present and resolvable. False on Classic, Spigot, and in a
     * bare test JVM with no server.
     */
    public static boolean adventureAvailable() {
        return modernServer() && resolve() != null;
    }

    /**
     * Modern tier floor check on a Bukkit version string such as
     * "1.20.5-R0.1-SNAPSHOT" or "26.4.1-...": 1.20.5 and anything
     * newer (including post-1.x numbering). Unparseable = not
     * modern, so the safe legacy path wins.
     */
    public static boolean isModernVersion(String bukkitVersion) {
        if (bukkitVersion == null) return false;
        int[] parts = new int[3];
        int part = 0;
        int value = 0;
        boolean anyDigit = false;
        for (int i = 0; i < bukkitVersion.length() && part < 3; i++) {
            char c = bukkitVersion.charAt(i);
            if (c >= '0' && c <= '9') {
                value = value * 10 + (c - '0');
                anyDigit = true;
            } else if (c == '.' && anyDigit) {
                parts[part++] = value;
                value = 0;
                anyDigit = false;
            } else {
                break;
            }
        }
        if (!anyDigit && part == 0) return false;
        if (part < 3) parts[part] = value;
        if (parts[0] != 1) return parts[0] > 1;
        if (parts[1] != 20) return parts[1] > 20;
        return parts[2] >= 5;
    }

    private static boolean modernServer() {
        try {
            Server server = Bukkit.getServer();
            return server != null
                    && isModernVersion(server.getBukkitVersion());
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Legacy {@code §} line as an Adventure Component (returned as
     * Object so no Adventure type leaks into shared signatures), or
     * null when Adventure is absent/unresolvable. This only checks
     * class presence; the send paths below additionally require a
     * Modern server before using it.
     */
    public static Object toComponent(String legacyLine) {
        Holder h = resolve();
        if (h == null) return null;
        try {
            return h.deserialize.invoke(h.legacySerializer,
                    normalize(legacyLine));
        } catch (Throwable t) {
            disable(t);
            return null;
        }
    }

    /** Chat line to one sender (player or console). */
    public static void send(CommandSender sender, String legacyLine) {
        if (sender == null) return;
        Holder h = modernServer() ? resolve() : null;
        if (h != null && h.audienceClass.isInstance(sender)) {
            try {
                Object component = h.deserialize.invoke(
                        h.legacySerializer,
                        normalize(legacyLine));
                h.audienceSendMessage.invoke(sender, component);
                return;
            } catch (Throwable t) {
                disable(t);
            }
        }
        sender.sendMessage(normalize(legacyLine));
    }

    /** Chat line to every online player and the console. */
    public static void broadcast(String legacyLine) {
        Holder h = modernServer() ? resolve() : null;
        if (h != null) {
            try {
                Server server = Bukkit.getServer();
                Object component = h.deserialize.invoke(
                        h.legacySerializer,
                        normalize(legacyLine));
                if (h.serverBroadcast != null) {
                    h.serverBroadcast.invoke(server, component);
                } else if (h.audienceClass.isInstance(server)) {
                    h.audienceSendMessage.invoke(server, component);
                } else {
                    throw new IllegalStateException(
                            "server is not an Adventure Audience");
                }
                return;
            } catch (Throwable t) {
                disable(t);
            }
        }
        Bukkit.broadcastMessage(normalize(legacyLine));
    }

    /** Action-bar line to one player. */
    public static void actionBar(Player player, String legacyLine) {
        if (player == null) return;
        Holder h = modernServer() ? resolve() : null;
        if (h != null && h.audienceClass.isInstance(player)) {
            try {
                Object component = h.deserialize.invoke(
                        h.legacySerializer,
                        normalize(legacyLine));
                h.audienceSendActionBar.invoke(player, component);
                return;
            } catch (Throwable t) {
                disable(t);
            }
        }
        player.spigot().sendMessage(ChatMessageType.ACTION_BAR,
                TextComponent.fromLegacyText(
                        normalize(legacyLine)));
    }

    /** Title/subtitle with tick timings (20 ticks = 1 second). */
    public static void title(Player player, String legacyTitle,
                             String legacySubtitle, int fadeInTicks,
                             int stayTicks, int fadeOutTicks) {
        if (player == null) return;
        Holder h = modernServer() ? resolve() : null;
        if (h != null && h.audienceClass.isInstance(player)) {
            try {
                Object times = h.titleTimesCreate.invoke(null,
                        Duration.ofMillis(Math.max(0, fadeInTicks) * 50L),
                        Duration.ofMillis(Math.max(0, stayTicks) * 50L),
                        Duration.ofMillis(Math.max(0, fadeOutTicks) * 50L));
                Object title = h.titleCreate.invoke(null,
                        h.deserialize.invoke(h.legacySerializer,
                                normalize(legacyTitle)),
                        h.deserialize.invoke(h.legacySerializer,
                                normalize(legacySubtitle)),
                        times);
                h.audienceShowTitle.invoke(player, title);
                return;
            } catch (Throwable t) {
                disable(t);
            }
        }
        player.sendTitle(normalize(legacyTitle), normalize(legacySubtitle),
                fadeInTicks, stayTicks, fadeOutTicks);
    }

    /** Resolve once; a failed resolution is cached as unusable. */
    private static Holder resolve() {
        Holder h = holder;
        if (h != null) return h.audienceClass == null ? null : h;
        synchronized (AdventureText.class) {
            h = holder;
            if (h != null) return h.audienceClass == null ? null : h;
            h = new Holder();
            try {
                Class<?> componentClass = Class.forName(
                        "net.kyori.adventure.text.Component");
                Class<?> audienceClass = Class.forName(
                        "net.kyori.adventure.audience.Audience");
                Class<?> serializerClass = Class.forName(
                        "net.kyori.adventure.text.serializer.legacy"
                                + ".LegacyComponentSerializer");
                Class<?> titleClass = Class.forName(
                        "net.kyori.adventure.title.Title");
                Class<?> timesClass = Class.forName(
                        "net.kyori.adventure.title.Title$Times");
                h.legacySerializer = serializerClass
                        .getMethod("legacySection").invoke(null);
                h.deserialize = serializerClass.getMethod(
                        "deserialize", String.class);
                h.audienceSendMessage = audienceClass.getMethod(
                        "sendMessage", componentClass);
                h.audienceSendActionBar = audienceClass.getMethod(
                        "sendActionBar", componentClass);
                h.audienceShowTitle = audienceClass.getMethod(
                        "showTitle", titleClass);
                h.titleCreate = titleClass.getMethod("title",
                        componentClass, componentClass, timesClass);
                h.titleTimesCreate = timesClass.getMethod("times",
                        Duration.class, Duration.class, Duration.class);
                try {
                    h.serverBroadcast = Server.class.getMethod(
                            "broadcast", componentClass);
                } catch (Throwable ignored) {
                    h.serverBroadcast = null;
                }
                // Publish the audience class last: it is the
                // all-or-nothing marker resolve() checks.
                h.audienceClass = audienceClass;
            } catch (Throwable t) {
                h = new Holder();
            }
            holder = h;
            return h.audienceClass == null ? null : h;
        }
    }

    /** Adventure failed mid-send: legacy for the rest of the run. */
    private static void disable(Throwable cause) {
        holder = new Holder();
        if (warned.compareAndSet(false, true)) {
            Logger.getLogger("Lotus").warning(
                    "Adventure text send failed (" + cause
                            + "); using legacy text for the rest of"
                            + " this run.");
        }
    }
}
