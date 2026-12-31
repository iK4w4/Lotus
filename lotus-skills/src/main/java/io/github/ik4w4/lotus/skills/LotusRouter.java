package io.github.ik4w4.lotus.skills;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import org.bukkit.command.CommandSender;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.List;
import java.util.logging.Logger;

/**
 * Bridge to the LotusCore command router + module registry, by
 * reflection so this module still compiles and runs against an older
 * LotusCore that lacks them (short commands keep working then).
 * Exact Core API used when present:
 *   LotusCoreApi.get().registerSubcommand(name, permission, handler)
 *     handler: io.github.ik4w4.lotus.core.api.LotusSubcommand
 *       boolean execute(CommandSender sender, String[] argsAfterSub)
 *       List<String> complete(CommandSender sender, String[] argsAfterSub)
 *   LotusCoreApi.get().registerModule(name, versionString)
 */
final class LotusRouter {
    interface Handler {
        boolean execute(CommandSender sender, String[] args);
        List<String> complete(CommandSender sender, String[] args);
    }

    private LotusRouter() { }

    /** True when Core accepted the subcommand; false on old Core. */
    static boolean registerSubcommand(Logger log, String name,
                                      String permission, String usage,
                                      final Handler handler) {
        try {
            Object api = LotusCoreApi.get();
            if (api == null) return false;
            Class<?> iface = Class.forName(
                    "io.github.ik4w4.lotus.core.api.LotusSubcommand");
            Object proxy = Proxy.newProxyInstance(iface.getClassLoader(),
                    new Class<?>[]{iface}, new InvocationHandler() {
                public Object invoke(Object p, Method m, Object[] a) {
                    String n = m.getName();
                    if ("execute".equals(n)) {
                        return Boolean.valueOf(handler.execute(
                                (CommandSender) a[0], (String[]) a[1]));
                    }
                    if ("complete".equals(n)) {
                        List<String> out = handler.complete(
                                (CommandSender) a[0], (String[]) a[1]);
                        return out == null ? Collections.emptyList() : out;
                    }
                    if ("toString".equals(n)) return "LotusSubcommandProxy";
                    if ("hashCode".equals(n)) return Integer.valueOf(
                            System.identityHashCode(p));
                    if ("equals".equals(n)) return Boolean.valueOf(p == a[0]);
                    return null;
                }
            });
            Object result;
            try {
                // Newer Core: usage line for /lotus help.
                Method register = api.getClass().getMethod(
                        "registerSubcommand", String.class, String.class,
                        String.class, iface);
                result = register.invoke(api, name, permission, usage, proxy);
            } catch (NoSuchMethodException e) {
                Method register = api.getClass().getMethod(
                        "registerSubcommand", String.class, String.class,
                        iface);
                result = register.invoke(api, name, permission, proxy);
            }
            return !(result instanceof Boolean)
                    || ((Boolean) result).booleanValue();
        } catch (NoSuchMethodException | ClassNotFoundException e) {
            return false; // old Core: caller keeps short commands working
        } catch (InvocationTargetException e) {
            log.warning("LotusCore registerSubcommand('" + name + "') failed: "
                    + e.getCause());
            return false;
        } catch (Exception | LinkageError e) {
            log.warning("LotusCore registerSubcommand('" + name + "') failed: " + e);
            return false;
        }
    }

    /** Remove a subcommand on disable; silently skipped on old Core. */
    static void unregisterSubcommand(String name) {
        try {
            Object api = LotusCoreApi.get();
            if (api == null) return;
            api.getClass().getMethod("unregisterSubcommand", String.class)
                    .invoke(api, name);
        } catch (Exception | LinkageError ignored) {
            // old Core has no router; dispatch() also guards isEnabled
        }
    }

    /** Module registry; silently skipped on old Core. */
    static void registerModule(Logger log, String name, String version) {
        try {
            Object api = LotusCoreApi.get();
            if (api == null) return;
            Method register = api.getClass().getMethod("registerModule",
                    String.class, String.class);
            register.invoke(api, name, version);
        } catch (NoSuchMethodException e) {
            // old Core: no registry, nothing else changes
        } catch (InvocationTargetException e) {
            log.warning("LotusCore registerModule('" + name + "') failed: "
                    + e.getCause());
        } catch (Exception | LinkageError e) {
            log.warning("LotusCore registerModule('" + name + "') failed: " + e);
        }
    }

    // ---- GUI navigation (docs/GUI-STANDARD.md) ----
    // Every navigable GUI: 54 slots, header 4, Back ARROW 45
    // (parent GUI, or the /lotus menu from a top-level GUI),
    // Previous ARROW 47, page BOOK 49, Next SPECTRAL_ARROW 51,
    // Close BARRIER 53 (an arrow is never Close). Mirrors Core
    // GuiNavigation without a compile-time dependency on it.
    static final int HEADER_SLOT = 4;
    static final int BACK_SLOT = 45;
    static final int PREV_SLOT = 47;
    static final int PAGE_SLOT = 49;
    static final int NEXT_SLOT = 51;
    static final int CLOSE_SLOT = 53;

    /**
     * Top-level GUI open: consume the menu-origin token Core set
     * when the player clicked a menu card (true once), false for a
     * direct command open or an old Core. The holder stores the
     * flag and sub-GUIs inherit it; Back/Close targets are the
     * same either way (direct opens still go Back to the menu).
     */
    static boolean consumeMenuOrigin(org.bukkit.entity.Player player) {
        try {
            Object api = LotusCoreApi.get();
            if (api == null || player == null) return false;
            Object result = api.getClass()
                    .getMethod("consumeMenuOrigin", java.util.UUID.class)
                    .invoke(api, player.getUniqueId());
            return result instanceof Boolean
                    && ((Boolean) result).booleanValue();
        } catch (Exception | LinkageError e) {
            return false; // old Core: treat as a direct open
        }
    }

    /** Back from a top-level GUI, through the menu command rules. */
    static void openMenu(org.bukkit.entity.Player player) {
        if (player != null) player.performCommand("lotus menu");
    }
}
