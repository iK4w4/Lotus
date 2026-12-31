package io.github.ik4w4.lotus.core.economy;

import java.util.UUID;

/**
 * An economy owned by another plugin, reached through Vault
 * (economy.provider: vault-external). The Vault-backed
 * implementation lives in the integration package so this interface
 * - and EconomyService - never load Vault classes on servers
 * without Vault.
 *
 * Amounts are doubles because Vault balances can carry fractions
 * (EssentialsX cents). Lotus itself only ever moves whole coins:
 * EconomyService floors the balance for display, checks the exact
 * balance before a charge, and deposits/withdraws whole amounts, so
 * a fractional remainder is never created or destroyed by Lotus
 * (admin set is the one exception: it sets the exact target).
 *
 * Implementations may throw RuntimeException on provider failure;
 * EconomyService catches it and reports Result.EXTERNAL_FAILURE.
 * Calls happen on whichever thread called EconomyService, under
 * Lotus's per-player balance lock, so Lotus-originated operations
 * on one player never overlap each other.
 */
public interface ExternalEconomy {

    /** Provider display name for logs, e.g. "Essentials Economy". */
    String name();

    /**
     * Make sure an account exists for this player, creating it when
     * the provider allows. False = no account and none could be
     * created; the operation must not proceed.
     */
    boolean ensureAccount(UUID uuid, String playerName);

    /**
     * Exact current balance, fractions included. 0 when the player
     * has no account (reading never creates one). NaN or a negative
     * value is treated as a provider failure by EconomyService.
     */
    double balance(UUID uuid);

    /** Deposit an exact amount. True only when it landed. */
    boolean deposit(UUID uuid, double amount);

    /** Withdraw an exact amount. True only when it landed. */
    boolean withdraw(UUID uuid, double amount);
}
