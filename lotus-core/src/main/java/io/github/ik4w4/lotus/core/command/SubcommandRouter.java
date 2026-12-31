package io.github.ik4w4.lotus.core.command;

import io.github.ik4w4.lotus.core.api.LotusSubcommand;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Registry and pure routing logic behind {@code /lotus <sub> ...}.
 * No Bukkit state: permission checks arrive as a {@link Predicate}, so
 * registration, visibility, tab-completion filtering and did-you-mean
 * suggestions are unit-testable without a server.
 *
 * <p>Names and aliases are case-insensitive and must be a single word
 * (letters, digits, '-' and '_'). Every entry has an owner: the
 * explicit owner passed to the owner-aware overloads, or - for the
 * legacy overloads - the registering class (first caller outside
 * the router/API/reflection, so a module's bridge class owns its
 * subcommands). Re-registering a taken name replaces the old entry
 * only for the same owner (a module re-registering on its own
 * reload); a different owner is rejected, as is unregistering or
 * re-permissioning another owner's entry, so one module can never
 * silently steal or remove another's command. This is accident
 * prevention between trusted in-process plugins, not a security
 * boundary.</p>
 */
public final class SubcommandRouter {

    /** One registered subcommand. Permission is mutable for live reload. */
    public static final class Entry {
        public final String name;
        public final String usage;
        public final String description;
        public final boolean admin;
        public final List<String> aliases;
        public final LotusSubcommand handler;
        /** Owning module/class; only it may replace/remove this entry. */
        public final String owner;
        private volatile String permission;

        Entry(String name, String permission, String usage, String description,
              boolean admin, List<String> aliases, LotusSubcommand handler,
              String owner) {
            this.name = name;
            this.owner = owner;
            this.permission = permission;
            this.usage = usage;
            this.description = description;
            this.admin = admin;
            this.aliases = aliases;
            this.handler = handler;
        }

        /** Permission node, or null/empty for "everyone may run this". */
        public String permission() {
            return permission;
        }

        void setPermission(String permission) {
            this.permission = permission;
        }

        public boolean visibleTo(Predicate<String> hasPermission) {
            String node = permission;
            return node == null || node.isEmpty() || hasPermission.test(node);
        }

        /**
         * May this entry be SHOWN (help line, tab-completion,
         * did-you-mean) to the sender? Player entries: same as
         * {@link #visibleTo}. Admin-grouped entries: only to an admin
         * sender ({@code lotus.admin} / op, decided by the caller) or
         * to a holder of the entry's own admin node (e.g. a
         * {@code lotus.shop.admin} moderator keeps the shop admin
         * line). An admin entry accidentally registered with a public
         * or player node therefore never leaks its usage to players.
         */
        public boolean visibleInHelp(Predicate<String> hasPermission,
                                     boolean adminSender) {
            if (!visibleTo(hasPermission)) {
                return false;
            }
            if (!admin || adminSender) {
                return true;
            }
            return looksAdmin(permission);
        }
    }

    /** Primary name -> entry, registration order (help order). */
    private final Map<String, Entry> byName = new LinkedHashMap<String, Entry>();
    /** Name or alias -> entry. */
    private final Map<String, Entry> byToken = new LinkedHashMap<String, Entry>();

    /**
     * Register (or replace, same primary name) a subcommand.
     * Returns false, changing nothing, on an invalid name/alias, a null
     * handler, or a token clash with a different subcommand.
     */
    public synchronized boolean register(String name, String permission,
                                         String usage, String description,
                                         boolean admin, LotusSubcommand handler,
                                         String... aliases) {
        return register(callerOwner(), name, permission, usage,
                description, admin, handler, aliases);
    }

    /**
     * Owner-aware register: {@code owner} (module/plugin name) is
     * recorded on the entry and is the only identity allowed to
     * replace, unregister or re-permission it later. A blank owner
     * is rejected.
     */
    public synchronized boolean register(String owner, String name,
                                         String permission,
                                         String usage, String description,
                                         boolean admin, LotusSubcommand handler,
                                         String... aliases) {
        String ownerId = normalizeOwner(owner);
        if (ownerId == null) {
            return false;
        }
        String primary = normalize(name);
        if (primary == null || handler == null) {
            return false;
        }
        List<String> aliasList = new ArrayList<String>();
        if (aliases != null) {
            for (String alias : aliases) {
                String normalized = normalize(alias);
                if (normalized == null) {
                    return false;
                }
                if (!normalized.equals(primary) && !aliasList.contains(normalized)) {
                    aliasList.add(normalized);
                }
            }
        }
        Entry existing = byName.get(primary);
        if (existing != null && !existing.owner.equals(ownerId)) {
            return false;
        }
        Entry clash = byToken.get(primary);
        if (clash != null && clash != existing) {
            return false;
        }
        for (String alias : aliasList) {
            Entry aliasOwner = byToken.get(alias);
            if (aliasOwner != null && aliasOwner != existing) {
                return false;
            }
        }
        if (existing != null) {
            byToken.values().removeAll(Collections.singleton(existing));
        }
        Entry entry = new Entry(primary,
                permission == null ? null : permission.trim(),
                usage == null || usage.trim().isEmpty()
                        ? "/lotus " + primary : usage.trim(),
                description == null ? "" : description.trim(),
                admin,
                Collections.unmodifiableList(aliasList),
                handler, ownerId);
        byName.put(primary, entry);
        byToken.put(primary, entry);
        for (String alias : aliasList) {
            byToken.put(alias, entry);
        }
        return true;
    }

    /**
     * Remove a subcommand and its aliases. True when one was removed.
     * Only the owning class may remove it (see class doc); another
     * module unregistering a name it does not own gets false and the
     * entry stays.
     */
    public synchronized boolean unregister(String name) {
        return unregister(callerOwner(), name);
    }

    /** Owner-aware unregister; false when absent or not yours. */
    public synchronized boolean unregister(String owner, String name) {
        String primary = normalize(name);
        String ownerId = normalizeOwner(owner);
        if (primary == null || ownerId == null) {
            return false;
        }
        Entry existing = byName.get(primary);
        if (existing == null || !existing.owner.equals(ownerId)) {
            return false;
        }
        byName.remove(primary);
        byToken.values().removeAll(Collections.singleton(existing));
        return true;
    }

    /** Look up by primary name or alias, case-insensitive. Null if none. */
    public synchronized Entry lookup(String token) {
        String normalized = normalize(token);
        return normalized == null ? null : byToken.get(normalized);
    }

    /** All entries in registration order. */
    public synchronized List<Entry> entries() {
        return new ArrayList<Entry>(byName.values());
    }

    /** Entries the sender may see/run, registration order. */
    public synchronized List<Entry> visible(Predicate<String> hasPermission) {
        List<Entry> out = new ArrayList<Entry>();
        for (Entry entry : byName.values()) {
            if (entry.visibleTo(hasPermission)) {
                out.add(entry);
            }
        }
        return out;
    }

    /**
     * Entries whose usage may be shown to the sender in help,
     * registration order: {@link #visible} plus the admin-group rule
     * of {@link Entry#visibleInHelp}. {@code adminSender} is the
     * caller's lotus.admin/op verdict for the sender.
     */
    public synchronized List<Entry> helpVisible(
            Predicate<String> hasPermission, boolean adminSender) {
        List<Entry> out = new ArrayList<Entry>();
        for (Entry entry : byName.values()) {
            if (entry.visibleInHelp(hasPermission, adminSender)) {
                out.add(entry);
            }
        }
        return out;
    }

    /**
     * Primary names (plus aliases) the sender may use, for completing
     * the first argument of /lotus. Permission-filtered: admin
     * subcommands never complete for players without the node.
     */
    public synchronized List<String> completableNames(
            Predicate<String> hasPermission) {
        return completableNames(hasPermission, true);
    }

    /** completableNames with the admin-group rule (see helpVisible). */
    public synchronized List<String> completableNames(
            Predicate<String> hasPermission, boolean adminSender) {
        List<String> out = new ArrayList<String>();
        for (Entry entry : byName.values()) {
            if (entry.visibleInHelp(hasPermission, adminSender)) {
                out.add(entry.name);
                out.addAll(entry.aliases);
            }
        }
        return out;
    }

    /**
     * Update a registered entry's permission node (config reload).
     * Owner-only, like unregister: a module cannot re-permission
     * (e.g. make public) another module's admin subcommand.
     */
    public synchronized boolean setPermission(String name, String permission) {
        return setPermission(callerOwner(), name, permission);
    }

    /** Owner-aware setPermission; false when absent or not yours. */
    public synchronized boolean setPermission(String owner, String name,
                                              String permission) {
        String ownerId = normalizeOwner(owner);
        Entry entry = lookup(name);
        if (entry == null || ownerId == null
                || !entry.owner.equals(ownerId)) {
            return false;
        }
        entry.setPermission(permission == null ? null : permission.trim());
        return true;
    }

    /** Trimmed owner id, or null when blank/absurdly long. */
    static String normalizeOwner(String owner) {
        if (owner == null) return null;
        String trimmed = owner.trim();
        return trimmed.isEmpty() || trimmed.length() > 128
                ? null : trimmed;
    }

    /**
     * Owner identity for the legacy overloads: the first stack frame
     * outside this router, the Core API facade and reflection/proxy
     * machinery. A suite module registering through its LotusRouter
     * bridge (reflectively) is therefore owned by that bridge class,
     * Core's own subcommands by CoreCommands, and a direct addon
     * call by the addon's registering class. Register and unregister
     * from the same class (or use the owner-aware overloads).
     */
    static String callerOwner() {
        StackTraceElement[] stack = Thread.currentThread().getStackTrace();
        for (StackTraceElement frame : stack) {
            String cls = frame.getClassName();
            if (cls.equals(SubcommandRouter.class.getName())
                    || cls.equals("io.github.ik4w4.lotus.core.api.LotusCoreApi")
                    || cls.equals("io.github.ik4w4.lotus.core.api.LotusAPI")
                    || cls.equals(Thread.class.getName())
                    || cls.startsWith("java.lang.reflect.")
                    || cls.startsWith("jdk.internal.reflect.")
                    || cls.startsWith("sun.reflect.")
                    || cls.startsWith("com.sun.proxy.")) {
                continue;
            }
            return cls;
        }
        return "unknown";
    }

    /**
     * Did-you-mean for an unknown token: the closest visible primary
     * name or alias within edit distance 2 (or a prefix of the typed
     * word), or null. Only visible entries are suggested, so admin
     * subcommands are not leaked to players.
     */
    public synchronized String suggest(String token,
                                       Predicate<String> hasPermission) {
        return suggest(token, hasPermission, true);
    }

    /** suggest with the admin-group rule (see helpVisible). */
    public synchronized String suggest(String token,
                                       Predicate<String> hasPermission,
                                       boolean adminSender) {
        String typed = normalize(token);
        if (typed == null) {
            return null;
        }
        String best = null;
        int bestDistance = Integer.MAX_VALUE;
        for (Entry entry : byName.values()) {
            if (!entry.visibleInHelp(hasPermission, adminSender)) {
                continue;
            }
            List<String> tokens = new ArrayList<String>();
            tokens.add(entry.name);
            tokens.addAll(entry.aliases);
            for (String candidate : tokens) {
                int distance = levenshtein(typed, candidate);
                boolean prefix = candidate.startsWith(typed)
                        || typed.startsWith(candidate);
                if ((distance <= 2 || prefix) && distance < bestDistance) {
                    best = candidate;
                    bestDistance = distance;
                }
            }
        }
        return best;
    }

    /** Lowercase single-word token, or null when invalid. */
    public static String normalize(String token) {
        if (token == null) {
            return null;
        }
        String trimmed = token.trim().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty() || trimmed.length() > 32) {
            return null;
        }
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_')) {
                return null;
            }
        }
        return trimmed;
    }

    /** Classic Levenshtein edit distance. */
    public static int levenshtein(String a, String b) {
        if (a.equals(b)) {
            return 0;
        }
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(
                        Math.min(current[j - 1] + 1, previous[j] + 1),
                        previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length()];
    }

    /** Admin grouping guess for the short register overload. */
    public static boolean looksAdmin(String permission) {
        if (permission == null) {
            return false;
        }
        String node = permission.trim().toLowerCase(Locale.ROOT);
        return node.endsWith(".admin") || node.endsWith(".others")
                || node.equals("lotus.admin");
    }
}
