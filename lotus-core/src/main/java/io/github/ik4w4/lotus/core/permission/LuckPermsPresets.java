package io.github.ik4w4.lotus.core.permission;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure plan for the one-time LuckPerms preset groups. No Bukkit and no
 * LuckPerms types: {@code LuckPermsSetup} executes this plan through
 * reflection, and the decision logic is unit-tested here.
 *
 * <p>The owner group gets NO wildcard by default: it carries
 * {@code lotus.admin} + {@code lotus.rank.owner} and inherits admin,
 * nothing from other plugins. The {@code *} node (every permission
 * on the server) is granted only when the owner explicitly opts in
 * with {@code permissions.owner-wildcard: true} before the preset
 * first runs.</p>
 *
 * <p>Groups are only ever CREATED. A group that already exists is
 * skipped untouched - its nodes, prefix and weight are never
 * overwritten - so an owner who pre-made (or later edited) a group
 * keeps exactly what they set. Note LuckPerms always ships a built-in
 * {@code default} group, so on a stock install {@code default} is
 * skipped and the Bukkit permission defaults (lotus.player defaults to
 * true in plugin.yml) cover new players until they are put in member.</p>
 */
public final class LuckPermsPresets {

    /** One preset group to create when absent. */
    public static final class GroupPlan {
        public final String name;
        public final int weight;
        /** Chat prefix, or null for none (default group). */
        public final String prefix;
        /** Permission nodes granted directly to the group. */
        public final List<String> nodes;
        /** Group this one inherits from, or null. */
        public final String parent;

        GroupPlan(String name, int weight, String prefix,
                  List<String> nodes, String parent) {
            this.name = name;
            this.weight = weight;
            this.prefix = prefix;
            this.nodes = Collections.unmodifiableList(
                    new ArrayList<String>(nodes));
            this.parent = parent;
        }
    }

    private LuckPermsPresets() {
    }

    /** The preset groups, lowest first (parents before children).
     *  Owner wildcard OFF: see {@link #plan(boolean)}. */
    public static List<GroupPlan> plan() {
        return plan(false);
    }

    /**
     * The preset groups. {@code ownerWildcard} is the explicit
     * opt-in (config {@code permissions.owner-wildcard}, default
     * false): true grants the owner group {@code *} (every
     * permission, all plugins); false grants only
     * {@code lotus.admin} + {@code lotus.rank.owner} on top of the
     * inherited admin/member/default chain.
     */
    public static List<GroupPlan> plan(boolean ownerWildcard) {
        List<GroupPlan> groups = new ArrayList<GroupPlan>();
        groups.add(new GroupPlan("default", 10, null,
                Arrays.asList("lotus.player"), null));
        groups.add(new GroupPlan("member", 50, "&a[MEMBER]",
                Arrays.asList("lotus.rank.member", "lotus.player"),
                "default"));
        groups.add(new GroupPlan("admin", 80, "&c&l[ADMIN]",
                Arrays.asList("lotus.admin", "lotus.rank.admin"),
                "member"));
        groups.add(new GroupPlan("owner", 100, "&c&l[OWNER]",
                ownerWildcard
                        ? Arrays.asList("*")
                        : Arrays.asList("lotus.admin", "lotus.rank.owner"),
                "admin"));
        return Collections.unmodifiableList(groups);
    }

    /** True when the group must be skipped because it already exists. */
    public static boolean shouldSkip(String groupName, Set<String> existing) {
        if (groupName == null || existing == null) {
            return false;
        }
        for (String name : existing) {
            if (name != null
                    && name.trim().toLowerCase(Locale.ROOT)
                            .equals(groupName.trim().toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    /** Plans still to create given the existing group names. */
    public static List<GroupPlan> toCreate(Set<String> existing) {
        return toCreate(existing, false);
    }

    /** As {@link #toCreate(Set)}, with the owner-wildcard opt-in. */
    public static List<GroupPlan> toCreate(Set<String> existing,
                                           boolean ownerWildcard) {
        List<GroupPlan> out = new ArrayList<GroupPlan>();
        for (GroupPlan group : plan(ownerWildcard)) {
            if (!shouldSkip(group.name, existing)) {
                out.add(group);
            }
        }
        return out;
    }

    /** Plans skipped because the group already exists. */
    public static List<GroupPlan> toSkip(Set<String> existing) {
        List<GroupPlan> out = new ArrayList<GroupPlan>();
        for (GroupPlan group : plan()) {
            if (shouldSkip(group.name, existing)) {
                out.add(group);
            }
        }
        return out;
    }
}
