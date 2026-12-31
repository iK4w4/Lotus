package io.github.ik4w4.lotus.skills;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.skills.api.event.QuestCompleteEvent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.time.LocalDate;
import java.time.temporal.WeekFields;
import java.util.ArrayList;
import java.util.List;

/**
 * Daily 3 + weekly 1 delivery quests. Pools are parsed once into the
 * validated config snapshot (MATERIAL:amount:coins:levelXp, rotated by
 * day/week in the config timezone); each rotation stamps the period.
 *
 * Collect order is the anti-dupe contract: verify items in storage,
 * atomically mark claimed (loser of any race pays nothing), remove
 * items, pay via Core, fire QuestCompleteEvent. A crash after the mark
 * loses the reward, never duplicates it.
 */
public final class Quests {
    /**
     * PDC tag LotusShop stamps on shop-bought items. Buy-deliver
     * guard: tagged stacks never count toward a quest and are never
     * taken by collect, so quest rewards cannot be bought. Checked
     * via getKeys() so the stored PDC type does not matter (the
     * 1.16.5 API has no type-less has()).
     */
    public static final NamespacedKey SHOP_BOUGHT =
            new NamespacedKey("lotus", "shop_bought");

    public static boolean isShopBought(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta()
                .getPersistentDataContainer().getKeys().contains(SHOP_BOUGHT);
    }

    public static final class Quest {
        public final String key, period;
        public final Material material;
        public final int amount;
        public final long coins, levelXp;
        /** Common Crate Keys granted on collect (never scaled). */
        public final int keys;

        public Quest(String k, String per, Material m, int a, long c, long x) {
            this(k, per, m, a, c, x, 0);
        }

        public Quest(String k, String per, Material m, int a, long c,
                     long x, int keys) {
            key = k; period = per; material = m; amount = a;
            coins = c; levelXp = x; this.keys = Math.max(0, keys);
        }

        Quest withPeriod(String per) {
            return new Quest(key, per, material, amount, coins, levelXp, keys);
        }
    }

    private final SkillsService service;

    public Quests(SkillsService s) { service = s; }

    public List<Quest> dailyForToday() {
        long day = service.today();
        String period = "d" + day;
        List<Quest> out = new ArrayList<Quest>();
        for (String tier : new String[]{"easy", "medium", "hard"}) {
            List<Quest> pool = service.config().dailyPools.get(tier);
            if (pool != null && !pool.isEmpty()) {
                out.add(pool.get(SkillCurve.rotationIndex(day, pool.size())).withPeriod(period));
            }
        }
        return out;
    }

    public Quest weeklyForThisWeek() {
        LocalDate now = LocalDate.now(service.zone());
        int week = now.get(WeekFields.ISO.weekOfWeekBasedYear());
        int year = now.get(WeekFields.ISO.weekBasedYear());
        List<Quest> pool = service.config().weeklyPool;
        if (pool == null || pool.isEmpty()) return null;
        return pool.get(SkillCurve.rotationIndex(year * 53L + week, pool.size()))
                .withPeriod("w" + year + "-" + week);
    }

    static String pretty(Material m) {
        String[] words = m.name().toLowerCase(java.util.Locale.ROOT)
                .split("_");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (sb.length() > 0) sb.append(' ');
            if (!w.isEmpty()) {
                sb.append(Character.toUpperCase(w.charAt(0)))
                        .append(w.substring(1));
            }
        }
        return sb.toString();
    }

    public boolean isClaimed(Player p, Quest q) {
        return service.store().questClaimed(p.getUniqueId(), q.key, q.period);
    }

    /**
     * Storage slots only: worn armour / offhand never count or get
     * taken, and shop-bought stacks (lotus:shop_bought) never count.
     */
    public int countInInventory(Player p, Material m) {
        int n = 0;
        for (ItemStack item : p.getInventory().getStorageContents()) {
            if (item != null && item.getType() == m && !isShopBought(item)) {
                n += item.getAmount();
            }
        }
        return n;
    }

    public boolean collect(Player p, Quest q) {
        SkillsConfig c = service.config();
        SkillsMessages msg = service.messages();
        if (!c.featQuests) {
            p.sendMessage(msg.get("feature-disabled"));
            return false;
        }
        int have = countInInventory(p, q.material);
        if (have < q.amount) {
            p.sendMessage(isClaimed(p, q)
                    ? msg.get("quest-already-claimed")
                    : msg.get("quest-not-enough",
                            "amount", q.amount,
                            "item", pretty(q.material),
                            "have", have));
            return false;
        }
        // Atomic gate: second collect (double click, race, re-entry) loses.
        if (!service.store().tryMarkQuestClaimed(p.getUniqueId(), q.key, q.period)) {
            p.sendMessage(msg.get("quest-already-claimed"));
            return false;
        }
        // Claim on disk before items move / coins pay: the claim row
        // is async, and a crash after the (sync) payout landed but
        // before the claim did would allow a second collect.
        if (!service.store().flush(5)) {
            // Claim not on disk: paying now could duplicate after a
            // crash. Nothing has moved yet, so unmark and let the
            // player retry instead of eating the quest.
            service.store().unmarkQuestClaimed(p.getUniqueId(), q.key, q.period);
            p.sendMessage(msg.get("quest-save-failed"));
            return false;
        }
        int left = q.amount;
        ItemStack[] contents = p.getInventory().getStorageContents();
        for (int i = 0; i < contents.length && left > 0; i++) {
            ItemStack item = contents[i];
            // Shop-bought stacks are skipped whole, never taken.
            if (item == null || item.getType() != q.material
                    || isShopBought(item)) continue;
            int take = Math.min(left, item.getAmount());
            left -= take;
            if (take >= item.getAmount()) p.getInventory().setItem(i, null);
            else item.setAmount(item.getAmount() - take);
        }
        // Config rewards are normal-preset base values; difficulty
        // scales the actual grant, the event and the message alike.
        long coins = DifficultyScale.scaleQuestCoins(q.coins);
        long levelXp = DifficultyScale.scaleLevelXp(q.levelXp);
        LotusCoreApi api = LotusCoreApi.get();
        // Report/event the coins that actually landed: at the
        // balance cap (or a cancelled/external-failed deposit) the
        // table amount would be a lie, items already taken.
        long paid = 0L;
        if (coins > 0) {
            long before = api.economy().getBalance(p.getUniqueId());
            if (api.economy().addCoinsSync(p.getUniqueId(), coins,
                    "quest:" + q.key) == CoinMath.Result.OK) {
                paid = Math.max(0L,
                        api.economy().getBalance(p.getUniqueId()) - before);
            }
        }
        if (levelXp > 0) api.level().addLevelXp(p.getUniqueId(), levelXp, "quest:" + q.key);
        if (q.keys > 0) {
            ItemStack keys = service.crateKey();
            keys.setAmount(Math.min(64, q.keys));
            SkillsService.giveOrDrop(p, keys);
        }
        Bukkit.getPluginManager().callEvent(
                new QuestCompleteEvent(p.getUniqueId(), q.key, paid));
        p.sendMessage(msg.get("quest-complete",
                "coins", CoinMath.format(paid),
                "level_xp", CoinMath.format(levelXp))
                + (q.keys > 0 ? msg.get("quest-complete-keys",
                        "keys", q.keys) : ""));
        if (coins > paid) {
            p.sendMessage(msg.get("purse-clamped",
                    "coins", CoinMath.format(coins - paid)));
        }
        c.soundQuest.play(p);
        return true;
    }
}
