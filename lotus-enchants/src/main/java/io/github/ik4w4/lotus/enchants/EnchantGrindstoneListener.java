package io.github.ik4w4.lotus.enchants;

import com.destroystokyo.paper.event.inventory.PrepareGrindstoneEvent;
import org.bukkit.Material;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;

import java.util.EnumMap;
import java.util.Map;

/**
 * Grindstone: strips Lotus enchants along with the vanilla ones
 * (no refund - the grindstone pays its vanilla XP orbs only).
 * A Lotus book in the grindstone yields a plain book.
 *
 * PrepareGrindstoneEvent is a Paper event on the classic tier
 * (Bukkit only gained it later), so this listener lives in its own
 * class and is registered inside a try/catch: on a Spigot classic
 * server the class fails to load, registration is skipped with a
 * log line, and everything else keeps working (grindstone then
 * leaves Lotus enchants on, documented in docs/CONFIG-LotusEnchants.md).
 */
final class EnchantGrindstoneListener implements Listener {
    private final EnchantsService service;

    EnchantGrindstoneListener(EnchantsService service) {
        this.service = service;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onGrindstone(PrepareGrindstoneEvent event) {
        if (!service.config().featGrindstone) return;
        ItemStack result = event.getResult();
        if (result == null || result.getType() == Material.AIR) return;
        ItemStack in0 = event.getInventory().getItem(0);
        ItemStack in1 = event.getInventory().getItem(1);
        boolean anyLotus = service.items().hasAny(in0)
                || service.items().hasAny(in1);
        if (!anyLotus) return;
        if ((in0 != null && in0.getAmount() != 1)
                || (in1 != null && in1.getAmount() != 1)) {
            event.setResult(null);
            return;
        }
        ItemStack stripped = result.clone();
        service.items().write(stripped,
                new EnumMap<EnchantDef, Integer>(EnchantDef.class),
                service.messages(), service.config());
        if (stripped.getType() == Material.ENCHANTED_BOOK
                && !service.items().hasAny(stripped)) {
            stripped.setType(Material.BOOK);
            // Plain book: no Lotus mark, name or book lore left.
            service.items().clearBookIdentity(stripped);
        }
        event.setResult(stripped);
    }
}
