package io.github.ik4w4.lotus.core.integration;

import io.github.ik4w4.lotus.core.LotusCorePlugin;
import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.data.PlayerData;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.OfflinePlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Vault Economy provider wrapping EconomyService (compileOnly against
 * libs/VaultAPI.jar; only instantiated when Vault is installed, so the
 * class never loads without it). Registered at Normal priority.
 *
 * Coins are whole: Vault double amounts are rounded to the nearest coin
 * (Math.round). A rounded amount of 0 succeeds without moving anything.
 * NaN/infinite/negative amounts fail. Banks are not supported.
 * Every operation goes through EconomyService, so CoinsChangeEvent,
 * the ledger and the balance cap all apply to Vault traffic too.
 */
public final class VaultEconomyProvider implements Economy {

    private final LotusCorePlugin plugin;

    public VaultEconomyProvider(LotusCorePlugin plugin) {
        this.plugin = plugin;
    }

    private LotusCoreApi api() {
        return LotusCoreApi.get();
    }

    private UUID uuidOf(String name) {
        LotusCoreApi api = api();
        if (api == null || name == null) {
            return null;
        }
        PlayerData data = api.players().getByName(name);
        return data == null ? null : data.getUuid();
    }

    private static long toCoins(double amount) {
        return Math.round(amount);
    }

    private static boolean invalidAmount(double amount) {
        return Double.isNaN(amount) || Double.isInfinite(amount) || amount < 0.0;
    }

    private EconomyResponse failure(double amount, UUID uuid, String error) {
        double balance = uuid == null || api() == null
                ? 0.0 : (double) api().economy().getBalance(uuid);
        return new EconomyResponse(amount, balance,
                EconomyResponse.ResponseType.FAILURE, error);
    }

    private EconomyResponse notImplemented() {
        return new EconomyResponse(0.0, 0.0,
                EconomyResponse.ResponseType.NOT_IMPLEMENTED, "Banks are not supported");
    }

    @Override
    public boolean isEnabled() {
        return plugin.isEnabled() && api() != null;
    }

    @Override
    public String getName() {
        return "LotusCore";
    }

    @Override
    public boolean hasBankSupport() {
        return false;
    }

    @Override
    public int fractionalDigits() {
        return 0;
    }

    @Override
    public String format(double amount) {
        LotusCoreApi api = api();
        String currency = api == null ? "Coins" : api.currencyName();
        return CoinMath.format(toCoins(amount)) + " " + currency;
    }

    @Override
    public String currencyNamePlural() {
        LotusCoreApi api = api();
        return api == null ? "Coins" : api.currencyName();
    }

    @Override
    public String currencyNameSingular() {
        return plugin.coreConfig().currencyNameSingular;
    }

    @Override
    public boolean hasAccount(String playerName) {
        return uuidOf(playerName) != null;
    }

    @Override
    public boolean hasAccount(OfflinePlayer player) {
        return player != null && api() != null
                && api().players().get(player.getUniqueId()) != null;
    }

    @Override
    public boolean hasAccount(String playerName, String worldName) {
        return hasAccount(playerName);
    }

    @Override
    public boolean hasAccount(OfflinePlayer player, String worldName) {
        return hasAccount(player);
    }

    @Override
    public double getBalance(String playerName) {
        UUID uuid = uuidOf(playerName);
        return uuid == null ? 0.0 : (double) api().economy().getBalance(uuid);
    }

    @Override
    public double getBalance(OfflinePlayer player) {
        if (player == null || api() == null) {
            return 0.0;
        }
        return (double) api().economy().getBalance(player.getUniqueId());
    }

    @Override
    public double getBalance(String playerName, String world) {
        return getBalance(playerName);
    }

    @Override
    public double getBalance(OfflinePlayer player, String world) {
        return getBalance(player);
    }

    @Override
    public boolean has(String playerName, double amount) {
        UUID uuid = uuidOf(playerName);
        return uuid != null && !invalidAmount(amount)
                && api().economy().getBalance(uuid) >= amount;
    }

    @Override
    public boolean has(OfflinePlayer player, double amount) {
        return player != null && api() != null && !invalidAmount(amount)
                && api().economy().getBalance(player.getUniqueId()) >= amount;
    }

    @Override
    public boolean has(String playerName, String worldName, double amount) {
        return has(playerName, amount);
    }

    @Override
    public boolean has(OfflinePlayer player, String worldName, double amount) {
        return has(player, amount);
    }

    private EconomyResponse withdraw(UUID uuid, double amount) {
        if (api() == null || uuid == null) {
            return failure(amount, uuid, "Unknown player");
        }
        if (invalidAmount(amount)) {
            return failure(amount, uuid, "Invalid amount");
        }
        long coins = toCoins(amount);
        if (coins == 0L) {
            return new EconomyResponse(amount,
                    (double) api().economy().getBalance(uuid),
                    EconomyResponse.ResponseType.SUCCESS, null);
        }
        CoinMath.Result result = api().economy().removeCoins(uuid, coins, "vault-withdraw");
        if (result != CoinMath.Result.OK) {
            return failure(amount, uuid, result.name());
        }
        return new EconomyResponse(amount,
                (double) api().economy().getBalance(uuid),
                EconomyResponse.ResponseType.SUCCESS, null);
    }

    private EconomyResponse deposit(UUID uuid, double amount) {
        if (api() == null || uuid == null) {
            return failure(amount, uuid, "Unknown player");
        }
        if (invalidAmount(amount)) {
            return failure(amount, uuid, "Invalid amount");
        }
        long coins = toCoins(amount);
        if (coins == 0L) {
            return new EconomyResponse(amount,
                    (double) api().economy().getBalance(uuid),
                    EconomyResponse.ResponseType.SUCCESS, null);
        }
        CoinMath.Result result = api().economy().addCoins(uuid, coins, "vault-deposit");
        if (result != CoinMath.Result.OK) {
            return failure(amount, uuid, result.name());
        }
        return new EconomyResponse(amount,
                (double) api().economy().getBalance(uuid),
                EconomyResponse.ResponseType.SUCCESS, null);
    }

    @Override
    public EconomyResponse withdrawPlayer(String playerName, double amount) {
        return withdraw(uuidOf(playerName), amount);
    }

    @Override
    public EconomyResponse withdrawPlayer(OfflinePlayer player, double amount) {
        return withdraw(player == null ? null : player.getUniqueId(), amount);
    }

    @Override
    public EconomyResponse withdrawPlayer(String playerName, String worldName, double amount) {
        return withdrawPlayer(playerName, amount);
    }

    @Override
    public EconomyResponse withdrawPlayer(OfflinePlayer player, String worldName, double amount) {
        return withdrawPlayer(player, amount);
    }

    @Override
    public EconomyResponse depositPlayer(String playerName, double amount) {
        return deposit(uuidOf(playerName), amount);
    }

    @Override
    public EconomyResponse depositPlayer(OfflinePlayer player, double amount) {
        return deposit(player == null ? null : player.getUniqueId(), amount);
    }

    @Override
    public EconomyResponse depositPlayer(String playerName, String worldName, double amount) {
        return depositPlayer(playerName, amount);
    }

    @Override
    public EconomyResponse depositPlayer(OfflinePlayer player, String worldName, double amount) {
        return depositPlayer(player, amount);
    }

    @Override
    public boolean createPlayerAccount(String playerName) {
        // Name-only accounts cannot be created: Lotus keys data by UUID,
        // and a name that has never joined has no known UUID.
        return hasAccount(playerName);
    }

    @Override
    public boolean createPlayerAccount(OfflinePlayer player) {
        if (player == null || api() == null) {
            return false;
        }
        if (hasAccount(player)) {
            return true;
        }
        String name = player.getName() == null ? "" : player.getName();
        return plugin.createAccount(player.getUniqueId(), name);
    }

    @Override
    public boolean createPlayerAccount(String playerName, String worldName) {
        return createPlayerAccount(playerName);
    }

    @Override
    public boolean createPlayerAccount(OfflinePlayer player, String worldName) {
        return createPlayerAccount(player);
    }

    @Override
    public EconomyResponse createBank(String name, String player) {
        return notImplemented();
    }

    @Override
    public EconomyResponse createBank(String name, OfflinePlayer player) {
        return notImplemented();
    }

    @Override
    public EconomyResponse deleteBank(String name) {
        return notImplemented();
    }

    @Override
    public EconomyResponse bankBalance(String name) {
        return notImplemented();
    }

    @Override
    public EconomyResponse bankHas(String name, double amount) {
        return notImplemented();
    }

    @Override
    public EconomyResponse bankWithdraw(String name, double amount) {
        return notImplemented();
    }

    @Override
    public EconomyResponse bankDeposit(String name, double amount) {
        return notImplemented();
    }

    @Override
    public EconomyResponse isBankOwner(String name, String playerName) {
        return notImplemented();
    }

    @Override
    public EconomyResponse isBankOwner(String name, OfflinePlayer player) {
        return notImplemented();
    }

    @Override
    public EconomyResponse isBankMember(String name, String playerName) {
        return notImplemented();
    }

    @Override
    public EconomyResponse isBankMember(String name, OfflinePlayer player) {
        return notImplemented();
    }

    @Override
    public List<String> getBanks() {
        return new ArrayList<String>();
    }
}
