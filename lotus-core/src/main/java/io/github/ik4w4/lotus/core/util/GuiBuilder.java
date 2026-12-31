package io.github.ik4w4.lotus.core.util;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Chest-GUI builder for Lotus modules and addons, both tiers.
 * Every click and drag in a built GUI is cancelled, so items can
 * never be taken; a slot may carry a click handler.
 *
 *   GuiBuilder gui = new GuiBuilder("&amp;5&amp;lShop", 3)
 *           .fill(new ItemBuilder(Material.BLACK_STAINED_GLASS_PANE)
 *                   .name("&amp;8").build())
 *           .set(13, buyItem, player -&gt; buy(player));
 *   gui.register(myPlugin);   // once, in onEnable
 *   gui.open(player);         // per use; build a fresh one per player
 *                             // when contents are player-specific
 *
 * Registering the same builder twice is a no-op. A builder is meant
 * to be built, opened and discarded; handlers capture whatever state
 * they need.
 */
public final class GuiBuilder implements Listener {

    /** Holder marker so clicks route back to their builder. */
    public static final class GuiHolder implements InventoryHolder {
        private final GuiBuilder builder;
        private Inventory inventory;

        GuiHolder(GuiBuilder builder) {
            this.builder = builder;
        }

        public GuiBuilder builder() {
            return builder;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final String title;
    private final int rows;
    private final Map<Integer, ItemStack> items =
            new HashMap<Integer, ItemStack>();
    private final Map<Integer, Consumer<Player>> handlers =
            new HashMap<Integer, Consumer<Player>>();
    private boolean registered;

    /** Title takes '&amp;' codes; rows clamp to 1-6. */
    public GuiBuilder(String title, int rows) {
        this.title = title == null ? "" : title;
        this.rows = Math.max(1, Math.min(6, rows));
    }

    public String title() {
        return title;
    }

    public int rows() {
        return rows;
    }

    public int size() {
        return rows * 9;
    }

    /** Place an item; out-of-range slots are ignored. */
    public GuiBuilder set(int slot, ItemStack item) {
        if (slot >= 0 && slot < size() && item != null) {
            items.put(slot, item);
        }
        return this;
    }

    /** Place an item with a click handler (click is still cancelled). */
    public GuiBuilder set(int slot, ItemStack item, Consumer<Player> onClick) {
        set(slot, item);
        if (slot >= 0 && slot < size() && onClick != null) {
            handlers.put(slot, onClick);
        }
        return this;
    }

    /** Fill every empty slot (call before set() for buttons). */
    public GuiBuilder fill(ItemStack item) {
        if (item != null) {
            for (int slot = 0; slot < size(); slot++) {
                if (!items.containsKey(slot)) {
                    items.put(slot, item);
                }
            }
        }
        return this;
    }

    /** Fill the outer border slots that are still empty. */
    public GuiBuilder border(ItemStack item) {
        if (item == null) {
            return this;
        }
        for (int slot = 0; slot < size(); slot++) {
            int row = slot / 9;
            int col = slot % 9;
            if ((row == 0 || row == rows - 1 || col == 0 || col == 8)
                    && !items.containsKey(slot)) {
                items.put(slot, item);
            }
        }
        return this;
    }

    /** Placed items by slot (raw state, for tests). */
    public Map<Integer, ItemStack> items() {
        return Collections.unmodifiableMap(items);
    }

    /**
     * Build the inventory (title colourised). Every placed item is
     * cloned with vanilla tooltip lore hidden (attributes, enchants,
     * ...), so no GUI item ever shows vanilla lines under its Lotus
     * name/lore, however the caller built it; the caller's stacks and
     * {@link #items()} stay untouched.
     */
    public Inventory build() {
        GuiHolder holder = new GuiHolder(this);
        Inventory inventory = Bukkit.createInventory(
                holder, size(), Text.color(title));
        holder.inventory = inventory;
        for (Map.Entry<Integer, ItemStack> entry : items.entrySet()) {
            inventory.setItem(entry.getKey(),
                    ItemBuilder.hideVanillaLore(entry.getValue()));
        }
        return inventory;
    }

    /** Build and open for a player. Main thread only. */
    public void open(Player player) {
        if (player != null) {
            player.openInventory(build());
        }
    }

    /** Register click handling under a plugin; safe to call twice. */
    public synchronized GuiBuilder register(Plugin plugin) {
        if (!registered && plugin != null) {
            Bukkit.getPluginManager().registerEvents(this, plugin);
            registered = true;
        }
        return this;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        handleClick(event);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof GuiHolder) {
            event.setCancelled(true);
        }
    }

    /**
     * Route one click: cancels it when it lands in any GuiBuilder GUI
     * (including shift-clicks from the player's own inventory while
     * one is open) and runs the slot handler. Static so a module with
     * its own listener can delegate instead of register()ing.
     * Returns true when the click belonged to a GuiBuilder GUI.
     */
    public static boolean handleClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof GuiHolder)) {
            return false;
        }
        event.setCancelled(true);
        GuiBuilder builder = ((GuiHolder) event.getInventory().getHolder())
                .builder();
        if (event.getClickedInventory() != event.getInventory()) {
            return true;
        }
        // Only plain left/right activate a handler (see MenuGui).
        if (event.getClick() != org.bukkit.event.inventory.ClickType.LEFT
                && event.getClick()
                        != org.bukkit.event.inventory.ClickType.RIGHT) {
            return true;
        }
        Consumer<Player> handler = builder.handlers.get(event.getSlot());
        if (handler != null && event.getWhoClicked() instanceof Player) {
            handler.accept((Player) event.getWhoClicked());
        }
        return true;
    }
}
