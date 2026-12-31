package io.github.ik4w4.lotus.core.api;

import org.bukkit.command.CommandSender;

import java.util.Collections;
import java.util.List;

/**
 * One {@code /lotus <name> ...} subcommand, registered by a Lotus module
 * through {@link LotusCoreApi#registerSubcommand(String, String, LotusSubcommand)}.
 *
 * <p>Every Lotus command lives under the single {@code /lotus} namespace;
 * short top-level commands (/menu, /shop, ...) are only aliases. The
 * router checks the registered permission before calling
 * {@link #execute} and hides the subcommand from help and tab-completion
 * for senders without it, but a handler must still validate its own
 * arguments and any finer-grained permissions (for example an
 * {@code .others} node) itself.</p>
 *
 * <p>Java 8: {@link #complete} has a default empty implementation, so a
 * handler only has to implement {@link #execute}.</p>
 */
public interface LotusSubcommand {

    /**
     * Run the subcommand. {@code args} are the arguments AFTER the
     * subcommand name: for {@code /lotus shop buy 3} the shop handler
     * receives {@code ["buy", "3"]}. Return true when handled (the
     * router never prints a usage line of its own).
     */
    boolean execute(CommandSender sender, String[] args);

    /**
     * Tab-completion candidates for the argument being typed.
     * {@code args} are the arguments after the subcommand name, the last
     * one being the partial word; the router prefix-filters the result,
     * so returning every candidate is fine. Default: no candidates.
     */
    default List<String> complete(CommandSender sender, String[] args) {
        return Collections.emptyList();
    }
}
