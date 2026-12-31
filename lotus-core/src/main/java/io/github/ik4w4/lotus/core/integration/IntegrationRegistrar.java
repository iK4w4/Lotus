package io.github.ik4w4.lotus.core.integration;

import io.github.ik4w4.lotus.core.LotusCorePlugin;
import io.github.ik4w4.lotus.core.economy.ExternalEconomy;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.ServicePriority;

/**
 * The only place that touches PlaceholderAPI / Vault classes directly.
 * LotusCorePlugin calls these methods only after checking the matching
 * plugin is installed, inside try/catch(Throwable), so a missing or
 * incompatible integration can never break LotusCore itself. Keeping
 * the references in this class means the plugin class loads fine on
 * servers without either integration.
 */
public final class IntegrationRegistrar {

    private IntegrationRegistrar() {
    }

    /** Register the %lotus_*% expansion. Returns it, or null on refusal. */
    public static Object registerPlaceholderApi(LotusCorePlugin plugin) {
        LotusPlaceholderExpansion expansion = new LotusPlaceholderExpansion(plugin);
        return expansion.register() ? expansion : null;
    }

    public static void unregisterPlaceholderApi(Object expansion) {
        if (expansion instanceof PlaceholderExpansion) {
            ((PlaceholderExpansion) expansion).unregister();
        }
    }

    /** Register the Vault Economy provider at Normal priority. */
    public static Object registerVault(LotusCorePlugin plugin) {
        VaultEconomyProvider provider = new VaultEconomyProvider(plugin);
        Bukkit.getServicesManager().register(
                Economy.class, provider, plugin, ServicePriority.Normal);
        return provider;
    }

    public static void unregisterVault(LotusCorePlugin plugin, Object provider) {
        if (provider instanceof Economy) {
            Bukkit.getServicesManager().unregister(Economy.class, (Economy) provider);
        }
    }

    /**
     * The external Vault Economy provider for
     * economy.provider: vault-external, or null when no provider is
     * registered yet. LotusCore's own provider never counts: in
     * external mode the plugin unregisters it first, and this guard
     * keeps a stale registration from feeding Lotus its own
     * balances back as "external".
     */
    public static ExternalEconomy lookupExternalVault() {
        RegisteredServiceProvider<Economy> registration =
                Bukkit.getServicesManager().getRegistration(Economy.class);
        if (registration == null) {
            return null;
        }
        Economy provider = registration.getProvider();
        if (provider == null || provider instanceof VaultEconomyProvider) {
            return null;
        }
        return new VaultExternalEconomy(provider);
    }
}
