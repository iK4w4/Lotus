package io.github.ik4w4.lotus.core.integration;

import io.github.ik4w4.lotus.core.economy.ExternalEconomy;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.util.UUID;

/**
 * ExternalEconomy over another plugin's Vault Economy provider
 * (economy.provider: vault-external; EssentialsX, CMI, ...).
 * CompileOnly against libs/VaultAPI.jar and only instantiated when
 * Vault is installed and a non-Lotus provider is registered, so
 * this class never loads without Vault.
 *
 * Accounts are addressed by OfflinePlayer (UUID-keyed, works for
 * known offline players - offline /pay included). Reading a
 * balance never creates an account; ensureAccount creates one
 * before a deposit/set/transfer-in, matching how the provider
 * itself treats a first join.
 */
public final class VaultExternalEconomy implements ExternalEconomy {

    private final Economy economy;

    public VaultExternalEconomy(Economy economy) {
        this.economy = economy;
    }

    @Override
    public String name() {
        String name = economy.getName();
        return name == null || name.trim().isEmpty()
                ? "external Vault provider" : name;
    }

    @Override
    public boolean ensureAccount(UUID uuid, String playerName) {
        OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
        return economy.hasAccount(player)
                || economy.createPlayerAccount(player);
    }

    @Override
    public double balance(UUID uuid) {
        OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
        return economy.hasAccount(player)
                ? economy.getBalance(player) : 0.0;
    }

    @Override
    public boolean deposit(UUID uuid, double amount) {
        EconomyResponse response = economy.depositPlayer(
                Bukkit.getOfflinePlayer(uuid), amount);
        return response != null && response.transactionSuccess();
    }

    @Override
    public boolean withdraw(UUID uuid, double amount) {
        EconomyResponse response = economy.withdrawPlayer(
                Bukkit.getOfflinePlayer(uuid), amount);
        return response != null && response.transactionSuccess();
    }
}
