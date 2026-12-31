package io.github.ik4w4.lotus.core.integration;

import io.github.ik4w4.lotus.core.permission.LuckPermsPresets;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Logger;

/**
 * One-time LuckPerms preset groups (default/member/admin/owner),
 * created through the LuckPerms API by REFLECTION ONLY - LotusCore has
 * no compile-time LuckPerms dependency and works unchanged without it
 * (Bukkit permission defaults in plugin.yml cover everyone).
 *
 * <p>Run delayed and async from LotusCorePlugin after enable (and
 * after a reload that turns permissions.auto-setup on). Behaviour:</p>
 * <ul>
 *   <li>auto-setup off, or the marker file
 *       {@code plugins/LotusCore/.lp-presets-done} exists: do nothing,
 *       write no marker.</li>
 *   <li>LuckPerms absent: log one info line, write NO marker, so
 *       installing LuckPerms later still triggers the setup.</li>
 *   <li>LuckPerms present: create each missing preset group with its
 *       weight, prefix, nodes and parent inheritance; a group that
 *       already exists is skipped untouched (never overwritten) and
 *       logged. The marker is written only after every group was
 *       processed and saved, so a failure retries on next enable.</li>
 * </ul>
 *
 * <p>API surface used (LuckPerms 5.x, all reflective):
 * LuckPermsProvider.get(), LuckPerms.getGroupManager(),
 * GroupManager.loadGroup/createAndLoadGroup/saveGroup,
 * Group.data().add(Node), Node.builder(String),
 * InheritanceNode.builder(String), PrefixNode.builder(String, int),
 * WeightNode.builder(int).</p>
 */
public final class LuckPermsSetup {

    public static final String MARKER_NAME = ".lp-presets-done";

    private LuckPermsSetup() {
    }

    /**
     * Execute the preset plan. Blocking (joins LuckPerms futures):
     * call from an async thread, never the main thread.
     *
     * @param dataFolder LotusCore data folder (marker lives here)
     * @param autoSetup  config permissions.auto-setup
     * @param luckPermsPresent whether the LuckPerms plugin is enabled
     * @return true when nothing remains to do (marker written or
     *         already present); false when a later retry may succeed
     */
    public static boolean run(Logger logger, File dataFolder,
                              boolean autoSetup, boolean luckPermsPresent) {
        return run(logger, dataFolder, autoSetup, luckPermsPresent, false);
    }

    /**
     * As {@link #run(Logger, File, boolean, boolean)}.
     *
     * @param ownerWildcard explicit opt-in (config
     *        {@code permissions.owner-wildcard}, default false):
     *        true grants a newly created owner group {@code *};
     *        false grants only the Lotus admin nodes. An owner
     *        group that already exists is skipped untouched either
     *        way - change it in LuckPerms directly.
     */
    public static boolean run(Logger logger, File dataFolder,
                              boolean autoSetup, boolean luckPermsPresent,
                              boolean ownerWildcard) {
        File marker = new File(dataFolder, MARKER_NAME);
        if (marker.exists()) {
            return true;
        }
        if (!autoSetup) {
            logger.info("LuckPerms preset setup is off "
                    + "(permissions.auto-setup: false); groups untouched.");
            return false;
        }
        if (!luckPermsPresent) {
            logger.info("LuckPerms not installed; skipping preset groups. "
                    + "Bukkit permission defaults apply (lotus.player). "
                    + "Install LuckPerms and restart to get the preset "
                    + "groups, or set permissions.auto-setup: false.");
            return false;
        }
        try {
            List<String> created = new ArrayList<String>();
            List<String> skipped = new ArrayList<String>();
            createPresets(logger, created, skipped, ownerWildcard);
            writeMarker(marker, created, skipped);
            logger.info("LuckPerms presets done. Created: "
                    + (created.isEmpty() ? "none" : created.toString())
                    + ". Skipped (already existed, untouched): "
                    + (skipped.isEmpty() ? "none" : skipped.toString())
                    + ". Marker " + MARKER_NAME + " written; delete it "
                    + "and restart to run this again.");
            return true;
        } catch (Throwable t) {
            logger.warning("LuckPerms preset setup failed: " + rootCause(t)
                    + ". No marker written; it will retry on next enable. "
                    + "Bukkit permission defaults still apply.");
            return false;
        }
    }

    private static void createPresets(Logger logger, List<String> created,
                                      List<String> skipped,
                                      boolean ownerWildcard) throws Exception {
        Class<?> provider = Class.forName("net.luckperms.api.LuckPermsProvider");
        Object api = provider.getMethod("get").invoke(null);
        Object groupManager = call(api, "getGroupManager");

        for (LuckPermsPresets.GroupPlan plan : LuckPermsPresets.plan(ownerWildcard)) {
            Object existing = loadGroup(groupManager, plan.name);
            if (existing != null) {
                skipped.add(plan.name);
                logger.info("LuckPerms group '" + plan.name
                        + "' already exists; skipped untouched "
                        + "(nodes/prefix/weight not overwritten).");
                continue;
            }
            Object group = join(call(groupManager, "createAndLoadGroup",
                    new Class<?>[]{String.class}, plan.name));
            if (group == null) {
                throw new IllegalStateException(
                        "createAndLoadGroup returned null for " + plan.name);
            }
            Object data = call(group, "data");
            for (String node : plan.nodes) {
                addNode(data, permissionNode(node));
            }
            if (plan.parent != null) {
                addNode(data, inheritanceNode(plan.parent));
            }
            if (plan.prefix != null) {
                addNode(data, prefixNode(plan.prefix, plan.weight));
            }
            addNode(data, weightNode(plan.weight));
            join(call(groupManager, "saveGroup",
                    new Class<?>[]{groupInterface(group)}, group));
            created.add(plan.name);
            logger.info("LuckPerms group '" + plan.name + "' created "
                    + "(weight " + plan.weight
                    + (plan.prefix == null ? "" : ", prefix " + plan.prefix)
                    + ", nodes " + plan.nodes
                    + (plan.parent == null ? "" : ", inherits " + plan.parent)
                    + ").");
        }
    }

    /** Existing group from storage, or null when it does not exist. */
    private static Object loadGroup(Object groupManager, String name)
            throws Exception {
        Object result = join(call(groupManager, "loadGroup",
                new Class<?>[]{String.class}, name));
        if (result instanceof Optional) {
            Optional<?> optional = (Optional<?>) result;
            return optional.isPresent() ? optional.get() : null;
        }
        return result;
    }

    private static Object permissionNode(String key) throws Exception {
        Class<?> node = Class.forName("net.luckperms.api.node.Node");
        Object builder = node.getMethod("builder", String.class).invoke(null, key);
        return call(builder, "build");
    }

    private static Object inheritanceNode(String parent) throws Exception {
        Class<?> type = Class.forName(
                "net.luckperms.api.node.types.InheritanceNode");
        Object builder = type.getMethod("builder", String.class)
                .invoke(null, parent);
        return call(builder, "build");
    }

    private static Object prefixNode(String prefix, int priority)
            throws Exception {
        Class<?> type = Class.forName(
                "net.luckperms.api.node.types.PrefixNode");
        Object builder = type.getMethod("builder", String.class, int.class)
                .invoke(null, prefix, Integer.valueOf(priority));
        return call(builder, "build");
    }

    private static Object weightNode(int weight) throws Exception {
        Class<?> type = Class.forName(
                "net.luckperms.api.node.types.WeightNode");
        Object builder = type.getMethod("builder", int.class)
                .invoke(null, Integer.valueOf(weight));
        return call(builder, "build");
    }

    private static void addNode(Object nodeMap, Object node) throws Exception {
        Class<?> nodeType = Class.forName("net.luckperms.api.node.Node");
        Method add = nodeMap.getClass().getMethod("add", nodeType);
        add.invoke(nodeMap, node);
    }

    /** The net.luckperms.api.model.group.Group interface of a group. */
    private static Class<?> groupInterface(Object group) throws Exception {
        return Class.forName("net.luckperms.api.model.group.Group");
    }

    private static Object call(Object target, String method) throws Exception {
        return target.getClass().getMethod(method).invoke(target);
    }

    private static Object call(Object target, String method,
                               Class<?>[] types, Object... args)
            throws Exception {
        return target.getClass().getMethod(method, types).invoke(target, args);
    }

    private static Object join(Object future) {
        if (future instanceof CompletableFuture) {
            return ((CompletableFuture<?>) future).join();
        }
        return future;
    }

    private static void writeMarker(File marker, List<String> created,
                                    List<String> skipped) throws Exception {
        File parent = marker.getAbsoluteFile().getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        String text = "LuckPerms preset groups processed by LotusCore on "
                + new Date() + ".\nCreated: " + created
                + "\nSkipped (already existed, untouched): " + skipped
                + "\nDelete this file and restart to run the setup again.\n";
        Files.write(marker.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static String rootCause(Throwable t) {
        Throwable cause = t;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        return cause.toString();
    }
}
