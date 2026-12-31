package io.github.ik4w4.lotus.pets;

import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/** Pet list (pets.list), parsed exactly as LotusShop did. */
public final class PetCatalog {
    public static final class Pet {
        public String id; public String name; public String entity;
        public long price; public Material icon; public String desc = "";
    }
    public final List<Pet> pets = new ArrayList<Pet>();
    private final Logger logger;

    public PetCatalog(FileConfiguration c, Logger logger) {
        this.logger = logger;
        loadPets(c);
    }
    private void warn(String key, Object value, String fallback) {
        if (logger != null) logger.warning("config " + key + " = " + value
                + " is invalid, using " + fallback + ".");
    }
    private void loadPets(FileConfiguration c) {
        Set<String> ids = new HashSet<String>();
        List<Map<?, ?>> rawList = c.getMapList("pets.list");
        for (int i = 0; i < rawList.size(); i++) {
            Map<?, ?> raw = rawList.get(i);
            String base = "pets.list[" + i + "]";
            Pet p = new Pet();
            p.id = str(raw, "id") == null ? "" : str(raw, "id").trim().toLowerCase();
            if (p.id.isEmpty() || !p.id.matches("[a-z0-9_-]+")
                    || !ids.add(p.id)) {
                // Ids are command tokens and comma-joined in the
                // DB: spaces/commas would corrupt both.
                warn(base + ".id", p.id,
                        "skipped (blank, duplicate, or not [a-z0-9_-])");
                continue;
            }
            p.name = str(raw, "name") == null ? p.id : str(raw, "name");
            p.entity = str(raw, "entity") == null ? ""
                    : str(raw, "entity").trim().toUpperCase();
            if (!PetSettings.entityExists(p.entity)) {
                warn(base + ".entity", p.entity,
                        "kept but unbuyable (unknown entity on this server version)");
            } else if (!PetService.isLivingType(
                    org.bukkit.entity.EntityType.valueOf(p.entity))) {
                warn(base + ".entity", p.entity,
                        "skipped (not a living entity)");
                continue;
            }
            Long price = num(raw, "price");
            if (price == null || !PetValidate.validPrice(price.longValue())) {
                // Missing/malformed price must never mean free.
                warn(base + ".price", raw.get("price"),
                        "skipped (price must be a whole number >= 0)");
                continue;
            }
            p.price = price.longValue();
            String iconName = str(raw, "icon");
            p.icon = material(iconName);
            if (p.icon == null || p.icon == Material.AIR) {
                warn(base + ".icon", iconName, "default PAPER");
                p.icon = Material.PAPER;
            }
            p.desc = str(raw, "desc") == null ? "" : str(raw, "desc");
            pets.add(p);
        }
        if (pets.size() > 28) {
            warn("pets.list", Integer.valueOf(pets.size()),
                    "GUI shows the first 28; the rest are "
                            + "buy/call by command only");
        }
    }
    public Pet pet(String id) {
        if (id == null) return null;
        for (Pet p : pets) if (p.id.equals(id)) return p;
        return null;
    }
    /**
     * Item material by name, or null when unknown on this tier
     * or not an item at all (WATER, FIRE, ... cannot be held in
     * an ItemStack, so they are invalid icons/items/keys).
     */
    public static Material material(String name) {
        if (name == null) return null;
        try {
            Material m = Material.valueOf(name.trim().toUpperCase());
            return m.isItem() ? m : null;
        } catch (IllegalArgumentException e) { return null; }
    }
    private static String str(Map<?, ?> m, String k) {
        Object v = m.get(k);
        return v == null ? null : String.valueOf(v);
    }
    private static Long num(Map<?, ?> m, String k) {
        Object v = m.get(k);
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            if (d != Math.floor(d)) return null;
            return Long.valueOf(((Number) v).longValue());
        }
        if (v != null) {
            long parsed = PetValidate.parseLong(String.valueOf(v), -1L);
            return parsed < 0 ? null : Long.valueOf(parsed);
        }
        return null;
    }
}
