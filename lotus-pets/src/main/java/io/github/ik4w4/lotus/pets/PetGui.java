package io.github.ik4w4.lotus.pets;

import io.github.ik4w4.lotus.core.economy.CoinMath;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Pets GUI (54 slots, GUI standard): pink corners 0/8, black
 * border, gray inner, header slot 4, Back-to-Menu 45, noise
 * toggle 47, Legend 49, particles toggle 51, Close barrier 53;
 * default 6 cards spaced 20/22/24/29/31/33,
 * compact bright lore. Click a card to buy / call / dismiss.
 * Pets are cosmetic and invulnerable: they cannot die.
 */
public final class PetGui implements Listener {
    static final class Holder implements InventoryHolder {
        boolean fromMenu;
        int generation = 0;
        UUID owner;
        Inventory inventory;
        public Inventory getInventory() { return inventory; }
    }

    private final LotusPetsPlugin plugin;
    private final PetService service;
    private int generation = 0;

    public PetGui(LotusPetsPlugin plugin, PetService service) {
        this.plugin = plugin; this.service = service;
    }
    private PetCatalog catalog() { return service.catalog(); }
    private PetSettings settings() { return service.settings(); }

    private ItemStack icon(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material == null
                || !material.isItem() ? Material.PAPER : material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(PetText.color(name));
            List<String> lines = new ArrayList<String>();
            for (String line : lore) lines.add(PetText.color(line));
            meta.setLore(io.github.ik4w4.lotus.core.util.Text
                    .compactLore(lines));
            meta.addItemFlags(PetGuiStyle.displayFlags());
            stack.setItemMeta(meta);
        }
        return stack;
    }
    private void fill(Inventory inv) {
        ItemStack border = icon(settings().fillerBorder, settings().fillerName);
        ItemStack checker = icon(settings().fillerChecker, settings().fillerName);
        ItemStack corner = icon(settings().fillerCorner, settings().fillerName);
        int size = inv.getSize();
        for (int i = 0; i < size; i++) {
            switch (PetGuiStyle.fillerKind(i, size)) {
                case CORNER: inv.setItem(i, corner); break;
                case CHECKER:
                case INNER: inv.setItem(i, checker); break;
                default: inv.setItem(i, border); break;
            }
        }
    }
    static final int NOISE_SLOT = 47;
    static final int LEGEND_SLOT = 49;
    static final int PARTICLES_SLOT = 51;
    private void nav(Inventory inv, Player player) {
        inv.setItem(LotusRouter.BACK_SLOT, icon(Material.ARROW,
                "&e← Back to Menu", "&e▶ Click to go back"));
        boolean noise = service.noiseOn(player.getUniqueId());
        inv.setItem(NOISE_SLOT, icon(Material.NOTE_BLOCK,
                "&d&lPet Noise: " + (noise ? "&aON" : "&cOFF"),
                "&e▶ Click to turn " + (noise ? "off" : "on")));
        inv.setItem(LEGEND_SLOT, icon(Material.BOOK, "&e&lLegend",
                "&7One active pet at a time",
                "&eLeft: &7buy / call / dismiss"));
        boolean particles = service.particlesOn(player.getUniqueId());
        inv.setItem(PARTICLES_SLOT, icon(Material.FIREWORK_ROCKET,
                "&d&lPet Particles: " + (particles ? "&aON" : "&cOFF"),
                "&e▶ Click to turn " + (particles ? "off" : "on")));
        inv.setItem(LotusRouter.CLOSE_SLOT, icon(Material.BARRIER,
                "&c✖ Close", "&e▶ Click to close"));
    }

    public void openPets(Player player) {
        openPets(player, LotusRouter.consumeMenuOrigin(player));
    }
    private void openPets(Player player, boolean fromMenu) {
        if (!service.gate(player)) return;
        Holder holder = new Holder();
        holder.fromMenu = fromMenu;
        holder.generation = generation;
        holder.owner = player.getUniqueId();
        holder.inventory = Bukkit.createInventory(holder, 54,
                PetText.color(settings().title));
        Inventory inv = holder.inventory;
        fill(inv);
        PetStore.State state = service.store().state(player.getUniqueId());
        int ownedPets = 0;
        for (PetCatalog.Pet pet : catalog().pets) {
            if (state.pets.contains(pet.id)) ownedPets++;
        }
        // Header is not clickable: no click hint, and the active
        // pet shows its display name, never the raw config id.
        inv.setItem(4, icon(Material.BONE, "&d&lPets",
                "&7Owned: &a" + ownedPets + "&7/&f" + catalog().pets.size()
                        + " &f· &7Active: &f"
                        + activePetName(catalog(), state.activePet)));
        int[] petSlots = petSlots(catalog().pets.size());
        for (int i = 0; i < petSlots.length; i++) {
            PetCatalog.Pet pet = catalog().pets.get(i);
            boolean owned = state.pets.contains(pet.id);
            boolean active = pet.id.equals(state.activePet);
            java.util.List<String> lore =
                    new java.util.ArrayList<String>();
            for (String line : wrapDesc(pet.desc)) lore.add("&7" + line);
            // No stats/perks/rarity exist: pets are cosmetic only,
            // so the card claims nothing beyond following you.
            lore.add("&7Cosmetic pet · follows you");
            lore.add(active ? "&a✔ ACTIVE" : owned ? "&a✔ OWNED"
                    : "&7Price &6" + CoinMath.format(
                            PetsDifficulty.scaledPrice(pet.price))
                            + " Coins");
            lore.add(active ? "&e▶ Click to dismiss"
                    : owned ? "&e▶ Click to call" : "&e▶ Click to buy");
            inv.setItem(petSlots[i], icon(pet.icon, pet.name,
                    lore.toArray(new String[0])));
        }
        nav(inv, player);
        player.openInventory(inv);
        service.playSound(player, "click");
    }

    /** Wrap a config desc to <=28 visible chars per lore line. */
    static java.util.List<String> wrapDesc(String desc) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        String plain = desc == null ? ""
                : PetText.strip(PetText.color(desc)).trim();
        if (plain.isEmpty()) { out.add("Cosmetic pet."); return out; }
        String line = "";
        for (String word : plain.split("\\s+")) {
            while (word.length() > 28) {
                if (!line.isEmpty()) { out.add(line); line = ""; }
                out.add(word.substring(0, 28));
                word = word.substring(28);
            }
            if (line.isEmpty()) line = word;
            else if (line.length() + 1 + word.length() <= 28) {
                line += " " + word;
            } else { out.add(line); line = word; }
        }
        if (!line.isEmpty()) out.add(line);
        return out;
    }

    /** Display name for an active-pet id (pretty id if unknown). */
    static String activePetName(PetCatalog catalog,
                                String activePet) {
        if (activePet == null || activePet.isEmpty()) return "none";
        PetCatalog.Pet pet = catalog == null ? null
                : catalog.pet(activePet);
        if (pet != null && pet.name != null
                && !pet.name.trim().isEmpty()) {
            return PetText.strip(PetText.color(pet.name)).trim();
        }
        StringBuilder out = new StringBuilder();
        for (String word : activePet.replace('-', '_').split("_")) {
            if (word.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            out.append(Character.toUpperCase(word.charAt(0)));
            if (word.length() > 1) {
                out.append(word.substring(1).toLowerCase(
                        java.util.Locale.ROOT));
            }
        }
        return out.length() == 0 ? "none" : out.toString();
    }

    /**
     * Spaced layout (canonical): cols 2/4/6 for up to 12 pets,
     * centred rows, so the default 6 sit at 20/22/24/29/31/33
     * exactly like the mod GUI. Above 12, dense inner grid, cap 28.
     */
    static int[] petSlots(int count) {
        int n = Math.max(0, Math.min(count, 28));
        int[] slots = new int[n];
        if (n <= 12) {
            int rows = Math.max(1, (n + 2) / 3);
            int startRow = 1 + (4 - rows) / 2;
            int idx = 0;
            for (int r = 0; r < rows && idx < n; r++) {
                int inRow = Math.min(3, n - idx);
                int[] cols = inRow == 1 ? new int[]{4}
                        : inRow == 2 && r == rows - 1 && n % 3 == 2
                                ? new int[]{2, 6}
                                : new int[]{2, 4, 6};
                for (int c = 0; c < inRow; c++) {
                    slots[idx++] = (startRow + r) * 9 + cols[c];
                }
            }
            return slots;
        }
        int s = 10;
        for (int i = 0; i < n; i++) {
            if (s % 9 == 8) s += 2;
            slots[i] = s++;
        }
        return slots;
    }
    static int petIndexAt(int slot, int count) {
        int[] slots = petSlots(count);
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] == slot) return i;
        }
        return -1;
    }

    public void closeAll() {
        generation++;
        for (Player player : Bukkit.getOnlinePlayers()) {
            Inventory top = player.getOpenInventory().getTopInventory();
            if (top != null && top.getHolder() instanceof Holder) {
                player.closeInventory();
            }
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder)) return;
        Holder holder = (Holder) event.getInventory().getHolder();
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player)) return;
        Player player = (Player) event.getWhoClicked();
        if (!player.hasPermission("lotus.pets.use")) {
            player.closeInventory();
            return;
        }
        if (holder.generation != generation) {
            player.closeInventory();
            return;
        }
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= event.getInventory().getSize()) return;
        if (holder.owner != null
                && !holder.owner.equals(player.getUniqueId())) {
            player.closeInventory();
            return;
        }
        // Lore promises left-click; right/shift/number/drop
        // clicks must never buy, dismiss or toggle.
        if (event.getClick() != ClickType.LEFT) return;
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || clicked.getType() == Material.AIR) return;
        service.playSound(player, "click");
        if (slot == LotusRouter.CLOSE_SLOT) {
            player.closeInventory();
            return;
        }
        if (slot == LotusRouter.BACK_SLOT) {
            LotusRouter.openMenu(player);
            return;
        }
        if (slot == NOISE_SLOT) {
            if (!player.hasPermission("lotus.pets.noise")) return;
            if (!service.actionGuard(player)) return;
            service.toggleNoise(player);
            openPets(player, holder.fromMenu);
            return;
        }
        if (slot == PARTICLES_SLOT) {
            if (!player.hasPermission("lotus.pets.particles")) return;
            if (!service.actionGuard(player)) return;
            service.toggleParticles(player);
            openPets(player, holder.fromMenu);
            return;
        }
        int index = petIndexAt(slot, catalog().pets.size());
        if (index >= 0) {
            PetCatalog.Pet pet = catalog().pets.get(index);
            PetStore.State state = service.store().state(player.getUniqueId());
            String need = pet.id.equals(state.activePet)
                    ? "lotus.pets.dismiss"
                    : state.pets.contains(pet.id) ? "lotus.pets.call"
                            : "lotus.pets.buy";
            if (!player.hasPermission(need)) return;
            if (pet.id.equals(state.activePet)) {
                if (!service.actionGuard(player)) return;
                service.dismissPet(player, true);
            } else {
                service.buyPet(player, pet);
            }
            openPets(player, holder.fromMenu);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        // Nothing to settle: buy/call/dismiss apply on click.
    }
}
