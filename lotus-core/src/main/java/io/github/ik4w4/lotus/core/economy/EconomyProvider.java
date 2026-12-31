package io.github.ik4w4.lotus.core.economy;

import java.util.Locale;

/**
 * Which economy holds the balances (config economy.provider).
 *
 * LOTUS (default): LotusCore's own Coins in SQLite, and LotusCore
 * registers itself as the Vault Economy provider for other plugins
 * (config integrations.vault).
 *
 * VAULT_EXTERNAL: an economy another plugin already registered with
 * Vault (EssentialsX, CMI, ...) holds the balances. Every Lotus
 * balance read and coin movement - /balance, /pay, shop, sell,
 * quests, prizes, crates, gamble, claims, perks, pets, enchants,
 * admin eco - goes through that provider instead, via
 * EconomyService. LotusCore does NOT register its own Vault
 * provider in this mode (it would shadow the external one).
 * If Vault or an external provider is missing, LotusCore logs a
 * clear WARN and falls back to LOTUS balances until one appears
 * (checked again shortly after startup and on every reload).
 *
 * Switching provider never migrates balances: each side keeps its
 * own numbers, and the Lotus-side column is only a last-seen mirror
 * while external is active.
 */
public enum EconomyProvider {

    LOTUS("lotus"),
    VAULT_EXTERNAL("vault-external");

    public final String id;

    EconomyProvider(String id) {
        this.id = id;
    }

    /**
     * Parse a config value (case/underscore/space tolerant), or null
     * when it names neither provider - the caller WARNs and uses
     * LOTUS.
     */
    public static EconomyProvider parse(String raw) {
        if (raw == null) {
            return null;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT)
                .replace('_', '-').replace(' ', '-');
        for (EconomyProvider provider : values()) {
            if (provider.id.equals(normalized)) {
                return provider;
            }
        }
        return null;
    }
}
