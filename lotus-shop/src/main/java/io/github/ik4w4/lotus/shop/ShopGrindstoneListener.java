package io.github.ik4w4.lotus.shop;

import com.destroystokyo.paper.event.inventory.PrepareGrindstoneEvent;
import org.bukkit.Material;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;

/**
 * Grindstone output of a shop-bought input stays tagged
 * (Round 2 tag propagation: grindstone must not launder the
 * shop_bought tag off bought gear/books).
 *
 * PrepareGrindstoneEvent is a Paper event on the classic tier,
 * so this listener lives in its own class and is registered
 * inside a try/catch (same pattern as LotusEnchants): on a
 * Spigot classic server registration is skipped with a log line.
 */
final class ShopGrindstoneListener implements Listener {
    private final ShopService service;

    ShopGrindstoneListener(ShopService service) {
        this.service = service;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onGrindstone(PrepareGrindstoneEvent event) {
        ItemStack result = event.getResult();
        if (result == null || result.getType() == Material.AIR) return;
        if (!service.anyShopBought(event.getInventory().getContents())) {
            return;
        }
        ItemStack tagged = result.clone();
        service.tagShopBought(tagged);
        event.setResult(tagged);
    }
}
