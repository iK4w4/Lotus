package io.github.ik4w4.lotus.pets;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.pets.api.event.PetBuyEvent;
import io.github.ik4w4.lotus.pets.api.event.PetCallEvent;
import io.github.ik4w4.lotus.pets.api.event.PetDismissEvent;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Fox;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * LotusPets behaviour, extracted from LotusShop ShopService:
 * buy/call/dismiss, cosmetic invulnerable pets (cannot die,
 * no push/pickup/breeding), per-player noise + particle
 * toggles, natural velocity follow task, join recall,
 * orphan reconcile.
 * Prices scale by difficulty shopPrice (PetsDifficulty).
 */
public final class PetService {
    public static final NamespacedKey PET_KEY =
            new NamespacedKey("lotus", "pet_owner");

    private final LotusPetsPlugin plugin;
    private final PetStore store;
    private final PetMessages messages;
    private volatile PetCatalog catalog;
    private volatile PetSettings settings;
    private final Map<UUID, UUID> petEntities = new HashMap<UUID, UUID>();
    private final Map<UUID, Long> lastAction = new HashMap<UUID, Long>();
    /** owner -> last friendly right-click (hearts) time. */
    private final Map<UUID, Long> lastPetInteract =
            new HashMap<UUID, Long>();
    /** owner -> when their dead pet may be called again. */
    private final Map<UUID, Long> petDeathReadyAt =
            new HashMap<UUID, Long>();
    /** owner -> pet id that is on death cooldown. */
    private final Map<UUID, String> petDeathPet =
            new HashMap<UUID, String>();
    /** owner -> natural-follow controller state. */
    private final Map<UUID, FollowState> followStates =
            new HashMap<UUID, FollowState>();

    /**
     * Per-owner follow state: smoothed anchor yaw, filtered
     * owner Y, previous anchor (velocity feed-forward),
     * commanded velocity (clampAccel base; entity velocity is
     * post-friction and must not be the base), still/stuck
     * counters and last pet position. Cleaned on dismiss,
     * quit, death, reset and shutdown.
     */
    private static final class FollowState {
        boolean init;
        boolean anchorInit;
        boolean sitting;
        double anchorYaw;
        double filteredY;
        double prevAnchorX, prevAnchorY, prevAnchorZ;
        double prevOwnerX, prevOwnerY, prevOwnerZ;
        double velX, velY, velZ;
        double lastX, lastY, lastZ;
        long stillTicks;
        long stuckTicks;
        long airborneTicks;
        // Cached wall-anchor side (0 right, 1 mirrored,
        // 2 behind): rechecked at most every 10 ticks or
        // when the primary anchor block changes, so the tick
        // does no routine block scans.
        int kind = -1;
        UUID petId;
        int anchorSide = -1;
        int anchorBlockX, anchorBlockY, anchorBlockZ;
        long wallCheckTick = -100L;
    }
    /** owner -> last auto-resummon attempt (throttle, ms). */
    private final Map<UUID, Long> lastResummonAttempt =
            new HashMap<UUID, Long>();
    /** owner -> pet id -> health when last dismissed (no heal). */
    private final Map<UUID, Map<String, Double>> petHealth =
            new HashMap<UUID, Map<String, Double>>();

    public PetService(LotusPetsPlugin plugin, PetStore store,
                      PetCatalog catalog, PetSettings settings,
                      PetMessages messages) {
        this.plugin = plugin; this.store = store;
        this.catalog = catalog; this.settings = settings;
        this.messages = messages;
    }
    public PetCatalog catalog() { return catalog; }
    public PetSettings settings() { return settings; }
    public PetStore store() { return store; }
    public PetMessages messages() { return messages; }
    private LotusCoreApi api() { return LotusCoreApi.get(); }

    public void reload(PetCatalog newCatalog, PetSettings newSettings) {
        this.catalog = newCatalog; this.settings = newSettings;
        lastAction.clear();
        stopTasks(); startTasks();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!featureOn(p)) { dismissPet(p, false); continue; }
            Entity e = activeEntity(p.getUniqueId());
            if (e instanceof LivingEntity) {
                LivingEntity living = (LivingEntity) e;
                PetCatalog.Pet def = catalog.pet(
                        store.state(p.getUniqueId()).activePet);
                applyPetFlags(living, p, def == null
                        ? living.getType().name()
                        : PetText.strip(PetText.color(def.name)));
            }
        }
    }
    public boolean featureOn(Player player) {
        if (!settings.petsEnabled) return false;
        return player == null
                || !settings.worldBlocked(player.getWorld().getName());
    }
    public boolean gate(Player player) {
        if (!settings.petsEnabled) {
            send(player, "feature-disabled"); playSound(player, "error");
            return false;
        }
        if (settings.worldBlocked(player.getWorld().getName())) {
            send(player, "world-blocked"); playSound(player, "error");
            return false;
        }
        return true;
    }
    public void send(Player player, String key, String... pairs) {
        List<String> all = new ArrayList<String>();
        if (pairs != null) for (String s : pairs) all.add(s);
        long balance = api() == null ? 0L
                : api().economy().getBalance(player.getUniqueId());
        all.add("player"); all.add(player.getName());
        all.add("coins"); all.add(CoinMath.format(balance));
        all.add("balance"); all.add(CoinMath.format(balance));
        messages.send(player, key, all.toArray(new String[0]));
    }
    public void playSound(Player player, String key) {
        PetSettings.SoundSpec spec = settings.sound(key);
        if (spec != null && spec.sound != null) {
            player.playSound(player.getLocation(), spec.sound,
                    spec.volume, spec.pitch);
        }
    }
    public boolean actionGuard(Player player) {
        long cooldown = settings.clickCooldownMs;
        if (cooldown <= 0) return true;
        long now = System.currentTimeMillis();
        Long last = lastAction.get(player.getUniqueId());
        if (last != null && now - last.longValue() < cooldown) return false;
        lastAction.put(player.getUniqueId(), Long.valueOf(now));
        return true;
    }
    private boolean charge(Player player, long price, String reason) {
        if (price < 0) {
            plugin.getLogger().warning("Refusing negative charge " + price
                    + " (" + reason + ") for " + player.getName());
            return false;
        }
        if (price == 0) return true;
        CoinMath.Result r = api().economy().removeCoins(
                player.getUniqueId(), price, reason);
        if (r != CoinMath.Result.OK) {
            send(player, "not-enough", "price", CoinMath.format(price),
                    "amount", "1", "item", reason);
            playSound(player, "error");
            return false;
        }
        return true;
    }

    public void buyPet(Player player, PetCatalog.Pet pet) {
        if (pet == null || !gate(player)) return;
        if (!actionGuard(player)) return;
        PetStore.State state = store.state(player.getUniqueId());
        if (state.pets.contains(pet.id)) { callPet(player, pet, true); return; }
        if (!petTypeValid(pet)) { send(player, "pet-unavailable"); return; }
        if (!PetValidate.validPrice(pet.price)) return;
        PetBuyEvent event = new PetBuyEvent(player.getUniqueId(), pet.id);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) return;
        if (!store.canSaveState(player.getUniqueId())) {
            // Bounded write queue full: refuse before charging.
            send(player, "storage-unavailable");
            playSound(player, "error");
            return;
        }
        long price = PetsDifficulty.scaledPrice(pet.price);
        if (!charge(player, price, "pet:" + pet.id)) return;
        state.pets.add(pet.id);
        if (!store.saveState(player.getUniqueId())) {
            plugin.getLogger().warning("Pet save not queued for "
                    + player.getName() + " (" + pet.id + "); kept in memory.");
        }
        send(player, "pet-bought", "name", PetText.color(pet.name),
                "item", PetText.strip(PetText.color(pet.name)),
                "price", CoinMath.format(price), "amount", "1");
        playSound(player, "pet");
        callPet(player, pet, false);
    }
    private boolean petTypeValid(PetCatalog.Pet pet) {
        try { return isLivingType(EntityType.valueOf(pet.entity)); }
        catch (Exception e) { return false; }
    }
    static boolean isLivingType(EntityType type) {
        return type != null && type.getEntityClass() != null
                && LivingEntity.class.isAssignableFrom(type.getEntityClass());
    }
    /** Seconds left on this pet's death cooldown, 0 = callable. */
    public long deathCooldownSecondsLeft(Player player,
                                         PetCatalog.Pet pet) {
        if (player == null || pet == null) return 0L;
        String dead = petDeathPet.get(player.getUniqueId());
        if (dead == null || !dead.equals(pet.id)) return 0L;
        Long readyAt = petDeathReadyAt.get(player.getUniqueId());
        if (readyAt == null) return 0L;
        return PetMath.cooldownRemainingSeconds(
                readyAt.longValue(), System.currentTimeMillis());
    }

    private void rememberHealth(UUID owner, String petId,
                                double health) {
        if (owner == null || petId == null || petId.isEmpty()
                || !(health > 0)) return;
        Map<String, Double> byPet = petHealth.get(owner);
        if (byPet == null) {
            byPet = new HashMap<String, Double>();
            petHealth.put(owner, byPet);
        }
        byPet.put(petId, Double.valueOf(health));
    }

    /** Remember the lower of stored/current health (ghost copies). */
    private void rememberHealthMin(UUID owner, String petId,
                                   double health) {
        Map<String, Double> byPet = petHealth.get(owner);
        Double stored = byPet == null ? null : byPet.get(petId);
        if (stored == null || health < stored.doubleValue()) {
            rememberHealth(owner, petId, health);
        }
    }

    public boolean callPet(Player player, PetCatalog.Pet pet, boolean announce) {
        if (pet == null || !featureOn(player)) return false;
        // Never spawn an unowned pet (stale active record after
        // migration/reset/catalog edit). Buy adds ownership first.
        if (!store.state(player.getUniqueId()).pets.contains(pet.id)) {
            return false;
        }
        // Death cooldown blocks manual recall too, not just the
        // auto-respawn timer: dismiss/call and relog are not a
        // respawn bypass. Checked before the event and before
        // dismissing the current pet, so a blocked call changes
        // nothing.
        long cooldownLeft = deathCooldownSecondsLeft(player, pet);
        if (cooldownLeft > 0) {
            if (announce) {
                send(player, "pet-cooldown",
                        "name", PetText.color(pet.name),
                        "item", PetText.strip(PetText.color(pet.name)),
                        "seconds", String.valueOf(cooldownLeft),
                        "price", "0", "amount", "1");
                playSound(player, "error");
            }
            return false;
        }
        if (pet.id.equals(petDeathPet.get(player.getUniqueId()))) {
            petDeathPet.remove(player.getUniqueId());
            petDeathReadyAt.remove(player.getUniqueId());
        }
        EntityType type;
        try { type = EntityType.valueOf(pet.entity); }
        catch (Exception e) { send(player, "pet-unavailable"); return false; }
        if (!isLivingType(type)) { send(player, "pet-unavailable"); return false; }
        PetCallEvent event = new PetCallEvent(player.getUniqueId(), pet.id);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) return false;
        Entity entity;
        try {
            entity = player.getWorld().spawnEntity(
                    anchorLocation(player, PetMath.kindOf(pet.entity), 0L), type);
        } catch (Exception e) {
            plugin.getLogger().warning("Pet spawn failed for "
                    + player.getName() + ": " + e);
            send(player, "pet-unavailable");
            return false;
        }
        if (!(entity instanceof LivingEntity)) { entity.remove(); return false; }
        // Spawn succeeded: only now dismiss the previous pet, so
        // a failed spawn never leaves the player petless with a
        // stale active-pet record.
        dismissPet(player, false);
        LivingEntity living = (LivingEntity) entity;
        String plainPet = PetText.strip(PetText.color(pet.name));
        applyPetFlags(living, player, plainPet);
        // Recall is not a heal: restore the health this pet had
        // when dismissed/switched/quit (full only for a new pet
        // or a death respawn, which clears the stored health).
        Map<String, Double> byPet = petHealth.get(player.getUniqueId());
        Double stored = byPet == null ? null : byPet.get(pet.id);
        if (stored != null) {
            living.setHealth(PetMath.restoredHealth(
                    stored.doubleValue(), living.getHealth()));
        }
        petEntities.put(player.getUniqueId(), living.getUniqueId());
        PetStore.State state = store.state(player.getUniqueId());
        state.activePet = pet.id;
        store.saveState(player.getUniqueId());
        if (announce) {
            send(player, "pet-called", "name", PetText.color(pet.name),
                    "item", plainPet, "price", "0", "amount", "1");
            playSound(player, "pet");
        }
        return true;
    }
    /** Flying pet types (kept for callers/tests; see PetMath). */
    static boolean isFlyerType(String entity) {
        return PetMath.kindOf(entity) == PetMath.KIND_FLYER;
    }

    /**
     * Every flag that makes a mob a Lotus cosmetic pet.
     * Entity AI stays ON so limb/wing animation and block
     * physics tick, but every vanilla goal is removed,
     * awareness is off and target is null: no wander, flee,
     * hunt, breed-seek, water-seek or look goal can run, so
     * the pet can never escape its owner. Gravity is on for
     * ground kinds (own ground, step/jump assist in the
     * follow tick) and off for flyer/swimmer kinds. No push,
     * no pickup, no breeding, no leash, not sitting.
     */
    void applyPetFlags(LivingEntity living, Player player,
                       String plainPet) {
        living.setCustomName(PetText.color(PetText.apply(
                settings.petNameFormat, "player", player.getName(),
                "pet", plainPet, "name", plainPet)));
        living.setCustomNameVisible(settings.petNameVisible);
        living.setRemoveWhenFarAway(false);
        living.setPersistent(true);
        living.setInvulnerable(settings.petInvulnerable);
        living.setCollidable(false);
        living.setAI(true);
        living.setGravity(PetMath.kindOf(living.getType().name())
                == PetMath.KIND_GROUND);
        if (living instanceof Mob) {
            removeGoals((Mob) living);
            ((Mob) living).setAware(false);
            ((Mob) living).setTarget(null);
        }
        if (living instanceof org.bukkit.entity.Sittable) {
            ((org.bukkit.entity.Sittable) living).setSitting(false);
        }
        noPush(living);
        living.setCanPickupItems(false);
        living.setSilent(!noiseOn(player.getUniqueId()));
        if (living.isLeashed()) living.setLeashHolder(null);
        living.getPersistentDataContainer().set(PET_KEY,
                PersistentDataType.STRING,
                player.getUniqueId().toString());
        if (living instanceof Tameable) {
            ((Tameable) living).setTamed(true);
            ((Tameable) living).setOwner(player);
        }
        if (living instanceof Fox) {
            ((Fox) living).setFirstTrustedPlayer(player);
        }
        if (living instanceof Animals) {
            ((Animals) living).setBreed(false);
        }
    }

    /**
     * Remove every vanilla goal (Paper MobGoals API, present
     * in both classic and modern API jars). Caught as
     * Throwable so a non-Paper server degrades to
     * setAware(false) instead of crashing on enable.
     */
    static void removeGoals(Mob mob) {
        try {
            Bukkit.getMobGoals().removeAllGoals(mob);
        } catch (Throwable ignored) { }
    }

    /**
     * Follow anchor target {x, y, z}: right + FORWARD of the
     * smoothed anchor yaw (default 1.65 + 1.65 = 2.33 blocks,
     * 45 degrees right of view centre, peripheral inside the
     * 51-degree half-FOV at FOV 70, clear of the crosshair).
     * If that spot is inside a solid block at pet height,
     * the mirrored left anchor is tried, then straight
     * behind the owner; first non-solid wins. The target is
     * then pushed out of the owner's 1.6-block personal
     * space. Y: ground = owner Y (teleport/spawn height
     * only; the tick ignores it and gravity owns ground Y),
     * flyer = filtered owner Y + hover + bob, axolotl =
     * filtered Y + swim-hover on land / +0.1 in water + bob.
     */
    double[] anchorTarget(Player owner,
                          org.bukkit.Location at, double anchorYaw,
                          int kind, double filteredY, long tick,
                          FollowState state) {
        boolean inWater = owner.isInWater();
        double y = kind == PetMath.KIND_GROUND
                ? at.getY()
                : filteredY + PetMath.hoverHeight(kind, inWater,
                        false, settings.followHover,
                        settings.followSwimHover)
                        + PetMath.bobOffset(tick, kind,
                                settings.followBobAmplitude,
                                settings.followBobPeriodTicks);
        double checkY = kind == PetMath.KIND_GROUND ? at.getY() : y;
        // Wall side choice is cached in the follow state:
        // block checks run at most every 10 ticks, or when
        // the primary anchor block changes. Spawn/recall
        // (state null) check directly, once.
        double[] primary = PetMath.anchorOffset(anchorYaw,
                settings.followRight, settings.followForward);
        int blockX = (int) Math.floor(at.getX() + primary[0]);
        int blockY = (int) Math.floor(checkY);
        int blockZ = (int) Math.floor(at.getZ() + primary[1]);
        int side;
        if (state != null && state.anchorSide >= 0
                && tick - state.wallCheckTick < 10L
                && blockX == state.anchorBlockX
                && blockY == state.anchorBlockY
                && blockZ == state.anchorBlockZ) {
            side = state.anchorSide;
        } else {
            side = 2;
            for (int i = 0; i < 3; i++) {
                double[] off = sideOffset(anchorYaw, i);
                if (!solidAt(owner.getWorld(),
                        at.getX() + off[0], checkY,
                        at.getZ() + off[1]) || i == 2) {
                    side = i;
                    break;
                }
            }
            if (state != null) {
                state.anchorSide = side;
                state.anchorBlockX = blockX;
                state.anchorBlockY = blockY;
                state.anchorBlockZ = blockZ;
                state.wallCheckTick = tick;
            }
        }
        double[] chosen = sideOffset(anchorYaw, side);
        double tx = at.getX() + chosen[0];
        double tz = at.getZ() + chosen[1];
        double[] separated = PetMath.separationTarget(
                at.getX(), at.getZ(), tx, tz, 1.6);
        return new double[] { separated[0], y, separated[1] };
    }

    /** Anchor offset by side: 0 right, 1 mirrored, 2 behind. */
    private double[] sideOffset(double anchorYaw, int side) {
        if (side == 0) {
            return PetMath.anchorOffset(anchorYaw,
                    settings.followRight, settings.followForward);
        }
        if (side == 1) {
            return PetMath.anchorOffset(anchorYaw,
                    -settings.followRight, settings.followForward);
        }
        return PetMath.anchorOffset(anchorYaw, 0.0,
                -Math.abs(settings.followForward));
    }

    private static boolean solidAt(World world, double x, double y,
                                   double z) {
        return world.getBlockAt((int) Math.floor(x),
                (int) Math.floor(y), (int) Math.floor(z))
                .getType().isSolid();
    }

    /** Spawn/recall anchor: owner yaw, unfiltered owner Y. */
    org.bukkit.Location anchorLocation(Player owner, int kind,
                                       long tick) {
        org.bukkit.Location at = owner.getLocation();
        double[] target = anchorTarget(owner, at, at.getYaw(),
                kind, at.getY(), tick, null);
        return new org.bukkit.Location(owner.getWorld(),
                target[0], target[1], target[2], at.getYaw(), 0f);
    }

    /**
     * Reset follow state at a teleport/spawn/recall anchor:
     * anchor yaw snaps to the owner, filtered Y to owner Y,
     * commanded velocity zero, counters cleared, standing.
     */
    private void resetFollowState(Player owner, Entity pet,
                                  org.bukkit.Location anchor) {
        FollowState state = new FollowState();
        org.bukkit.Location at = owner.getLocation();
        state.init = true;
        state.anchorInit = true;
        state.anchorYaw = at.getYaw();
        state.filteredY = at.getY();
        state.prevAnchorX = anchor.getX();
        state.prevAnchorY = anchor.getY();
        state.prevAnchorZ = anchor.getZ();
        state.prevOwnerX = at.getX();
        state.prevOwnerY = at.getY();
        state.prevOwnerZ = at.getZ();
        state.lastX = anchor.getX();
        state.lastY = anchor.getY();
        state.lastZ = anchor.getZ();
        followStates.put(owner.getUniqueId(), state);
        if (pet instanceof org.bukkit.entity.Sittable) {
            ((org.bukkit.entity.Sittable) pet).setSitting(false);
        }
    }

    /**
     * Teleport rescue/recall to the anchor (owner yaw) with
     * a particle + sound cue so the owner sees it happen.
     * The only teleports in follow: past teleport-distance,
     * world change, stuck rescue, recall and spawn.
     */
    private void teleportToAnchor(Player owner, LivingEntity pet,
                                  int kind, boolean cue) {
        org.bukkit.Location anchor = anchorLocation(owner, kind,
                tickCount);
        double yaw = PetMath.yawTowards(
                owner.getLocation().getX() - anchor.getX(),
                owner.getLocation().getZ() - anchor.getZ());
        anchor.setYaw((float) yaw);
        pet.teleport(anchor);
        pet.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
        resetFollowState(owner, pet, anchor);
        if (cue) {
            owner.getWorld().spawnParticle(
                    org.bukkit.Particle.PORTAL,
                    anchor.clone().add(0, 0.8, 0),
                    12, 0.3, 0.4, 0.3, 0.0);
            playSound(owner, "pet");
        }
    }

    /**
     * Friendly right-click on your own pet: hearts + sound on
     * cooldown, pet turns to look at you. Vanilla interaction
     * stays cancelled by the listener (bucket/leash/feed/ride
     * guards, owner included); this is cosmetic only.
     */
    public void friendlyInteract(Player player, Entity entity) {
        if (!(entity instanceof LivingEntity)) return;
        UUID owner = petOwner(entity);
        if (owner == null || !owner.equals(player.getUniqueId())) {
            return;
        }
        long now = System.currentTimeMillis();
        Long last = lastPetInteract.get(player.getUniqueId());
        if (last != null && now - last.longValue()
                < settings.interactCooldownMs) return;
        lastPetInteract.put(player.getUniqueId(), Long.valueOf(now));
        org.bukkit.Location at = entity.getLocation();
        entity.getWorld().spawnParticle(
                org.bukkit.Particle.HEART,
                at.clone().add(0, 0.8, 0), 5, 0.3, 0.3, 0.3, 0.0);
        playSound(player, "pet");
        double yaw = PetMath.yawTowards(
                player.getLocation().getX() - at.getX(),
                player.getLocation().getZ() - at.getZ());
        entity.setRotation((float) yaw, 0f);
    }

    /** Call by id (owned only). True when called. */
    public boolean callPetById(Player player, String petId) {
        PetCatalog.Pet pet = catalog.pet(petId);
        if (pet == null) {
            send(player, "pet-unknown", "pet",
                    petId == null ? "" : petId);
            playSound(player, "error");
            return false;
        }
        if (!store.state(player.getUniqueId()).pets.contains(pet.id)) {
            send(player, "pet-not-owned",
                    "name", PetText.color(pet.name),
                    "price", CoinMath.format(PetsDifficulty.scaledPrice(pet.price)));
            playSound(player, "error");
            return false;
        }
        return callPet(player, pet, true);
    }
    /**
     * Recall: bring the active pet to the visible anchor NOW
     * (teleport, facing the owner), or re-summon it there if
     * the entity is gone. Message + sound either way, so the
     * owner always knows where the pet is.
     */
    public boolean recallPet(Player player) {
        PetStore.State state = store.state(player.getUniqueId());
        PetCatalog.Pet pet = state.activePet.isEmpty()
                ? null : catalog.pet(state.activePet);
        if (pet == null) {
            send(player, "pet-none");
            playSound(player, "error");
            return false;
        }
        Entity e = activeEntity(player.getUniqueId());
        if (e == null || e.isDead()) {
            petEntities.remove(player.getUniqueId());
            return callPet(player, pet, true);
        }
        teleportToAnchor(player, (LivingEntity) e,
                PetMath.kindOf(pet.entity), false);
        send(player, "pet-recalled", "name", PetText.color(pet.name),
                "item", PetText.strip(PetText.color(pet.name)),
                "price", "0", "amount", "1");
        playSound(player, "pet");
        return true;
    }
    /**
     * No-push team (collisionRule NEVER): vanilla pushableBy
     * excludes NEVER-team entities both ways, so the pet can
     * never push a player and cannot be pushed, on top of
     * setCollidable(false). Name avoids the lotus* prefix the
     * World nametag prune unregisters on viewer boards.
     */
    static void noPush(LivingEntity living) {
        try {
            Scoreboard board = Bukkit.getScoreboardManager()
                    .getMainScoreboard();
            Team team = board.getTeam("zzlotuspets");
            if (team == null) team = board.registerNewTeam("zzlotuspets");
            team.setOption(Team.Option.COLLISION_RULE,
                    Team.OptionStatus.NEVER);
            // No NAME_TAG_VISIBILITY override: pets.name.visible
            // (default false, look-to-see) governs the plate.
            team.setAllowFriendlyFire(false);
            String entry = living.getUniqueId().toString();
            if (!team.hasEntry(entry)) team.addEntry(entry);
        } catch (Exception ignored) { }
    }

    static void clearNoPush(Entity entity) {
        if (entity == null) return;
        try {
            Team team = Bukkit.getScoreboardManager()
                    .getMainScoreboard().getTeam("zzlotuspets");
            if (team != null) {
                team.removeEntry(entity.getUniqueId().toString());
            }
        } catch (Exception ignored) { }
    }

    public void dismissPet(Player player, boolean clearActive) {
        if (clearActive) {
            String was = store.state(player.getUniqueId()).activePet;
            boolean hasEntity = petEntities
                    .containsKey(player.getUniqueId());
            if ((was == null || was.isEmpty()) && !hasEntity) {
                send(player, "pet-none");
                return;
            }
            PetDismissEvent event = new PetDismissEvent(
                    player.getUniqueId(), was == null ? "" : was);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) return;
        }
        followStates.remove(player.getUniqueId());
        UUID entityId = petEntities.remove(player.getUniqueId());
        if (entityId != null) {
            Entity e = Bukkit.getEntity(entityId);
            if (e instanceof LivingEntity && !e.isDead()) {
                rememberHealth(player.getUniqueId(),
                        store.state(player.getUniqueId()).activePet,
                        ((LivingEntity) e).getHealth());
            }
            if (e != null) { clearNoPush(e); e.remove(); }
        }
        if (clearActive) {
            PetStore.State state = store.state(player.getUniqueId());
            String was = state.activePet;
            if (was == null || was.isEmpty()) {
                send(player, "pet-none");
                return;
            }
            state.activePet = "";
            store.saveState(player.getUniqueId());
            PetCatalog.Pet pet = catalog.pet(was);
            send(player, "pet-dismissed",
                    "name", pet == null ? was : PetText.color(pet.name),
                    "item", pet == null ? was
                            : PetText.strip(PetText.color(pet.name)),
                    "price", "0", "amount", "1");
        }
    }
    /** Admin reset: dismiss + forget owned/active. */
    public void resetPlayer(UUID uuid) {
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            dismissPet(online, false);
        } else {
            // Offline reset must still remove the live entity,
            // or a ghost pet stays in the world until next join.
            UUID entityId = petEntities.remove(uuid);
            if (entityId != null) {
                Entity e = Bukkit.getEntity(entityId);
                if (e != null) { clearNoPush(e); e.remove(); }
            }
        }
        PetStore.State state = store.state(uuid);
        state.pets.clear();
        state.activePet = "";
        petDeathPet.remove(uuid);
        petDeathReadyAt.remove(uuid);
        petHealth.remove(uuid);
        followStates.remove(uuid);
        store.saveState(uuid);
    }
    /**
     * Pet protection: players cannot damage Lotus pets (melee,
     * projectile, player-primed TNT) unless pets.friendly-fire.
     * True when cancelled. Mobs/environment still can.
     */
    /** All damage to an invulnerable cosmetic pet is cancelled. */
    public boolean onPetDamage(
            org.bukkit.event.entity.EntityDamageEvent event) {
        if (!(event.getEntity() instanceof LivingEntity)) return false;
        if (!event.getEntity().getPersistentDataContainer()
                .has(PET_KEY, PersistentDataType.STRING)) return false;
        // Shared decision (PetMath, compile-shared with the mod
        // port): invulnerable cancels every cause. Player-caused
        // attribution needs the by-entity event below, so this
        // plain-damage path passes playerCaused=false.
        if (!PetMath.damageToPetCancelled(settings.petInvulnerable,
                settings.petFriendlyFire, false)) return false;
        event.setCancelled(true);
        return true;
    }

    public boolean onPetDamage(
            org.bukkit.event.entity.EntityDamageByEntityEvent event) {
        // Cosmetic pets never fight: damage BY a pet (melee or
        // its projectile) is cancelled, whatever it targeted.
        org.bukkit.entity.Entity damager = event.getDamager();
        boolean shooterIsPet = damager
                instanceof org.bukkit.entity.Projectile
                && ((org.bukkit.entity.Projectile) damager).getShooter()
                        instanceof org.bukkit.entity.Entity
                && isPet((org.bukkit.entity.Entity)
                        ((org.bukkit.entity.Projectile) damager)
                                .getShooter());
        if (PetMath.damageByPetCancelled(isPet(damager),
                shooterIsPet)) {
            event.setCancelled(true);
            return true;
        }
        if (onPetDamage((org.bukkit.event.entity.EntityDamageEvent)
                event)) return true;
        if (!(event.getEntity() instanceof LivingEntity)) return false;
        LivingEntity victim = (LivingEntity) event.getEntity();
        if (!victim.getPersistentDataContainer()
                .has(PET_KEY, PersistentDataType.STRING)) return false;
        boolean playerCaused = damager instanceof Player;
        if (!playerCaused && damager instanceof org.bukkit.entity.Projectile) {
            playerCaused = ((org.bukkit.entity.Projectile) damager)
                    .getShooter() instanceof Player;
        }
        if (!playerCaused && damager instanceof org.bukkit.entity.TNTPrimed) {
            playerCaused = ((org.bukkit.entity.TNTPrimed) damager)
                    .getSource() instanceof Player;
        }
        if (!playerCaused
                && damager instanceof org.bukkit.entity.EnderCrystal) {
            playerCaused = true;
        }
        if (!playerCaused && damager instanceof org.bukkit.entity.Tameable) {
            org.bukkit.entity.AnimalTamer owner =
                    ((org.bukkit.entity.Tameable) damager).getOwner();
            playerCaused = owner instanceof Player;
        }
        if (!PetMath.damageToPetCancelled(settings.petInvulnerable,
                settings.petFriendlyFire, playerCaused)) return false;
        event.setCancelled(true);
        return true;
    }
    public boolean isPet(org.bukkit.entity.Entity entity) {
        return entity != null && entity.getPersistentDataContainer()
                .has(PET_KEY, PersistentDataType.STRING);
    }

    public UUID petOwner(org.bukkit.entity.Entity entity) {
        if (entity == null) return null;
        String owner = entity.getPersistentDataContainer()
                .get(PET_KEY, PersistentDataType.STRING);
        if (owner == null) return null;
        try { return UUID.fromString(owner); }
        catch (IllegalArgumentException e) { return null; }
    }
    /**
     * Schedule the auto-respawn of a dead pet still active for its
     * owner. The task re-checks active pet / existing entity /
     * cooldown at fire time, so manual calls, dismissals and
     * pet switches in between can never duplicate it.
     */
    private void scheduleRespawn(final UUID ownerId,
                                 final String petId, long delayTicks) {
        if (petId == null || petId.isEmpty()) return;
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            public void run() {
                Player p = Bukkit.getPlayer(ownerId);
                if (p == null || !featureOn(p)) return;
                PetStore.State state = store.state(ownerId);
                if (!petId.equals(state.activePet)) return;
                if (petEntities.containsKey(ownerId)) return;
                PetCatalog.Pet petDef = catalog.pet(petId);
                if (petDef != null) callPet(p, petDef, false);
            }
        }, Math.max(0L, delayTicks));
    }

    public void petDied(LivingEntity pet) {
        String owner = pet.getPersistentDataContainer()
                .get(PET_KEY, PersistentDataType.STRING);
        if (owner == null) return;
        final UUID ownerId;
        try { ownerId = UUID.fromString(owner); }
        catch (IllegalArgumentException e) { return; }
        UUID known = petEntities.get(ownerId);
        if (known != null && !known.equals(pet.getUniqueId())) {
            // A duplicate ghost died, not the active pet: no
            // cooldown, no respawn schedule, active pet untouched
            // (this used to schedule a second live pet).
            return;
        }
        petEntities.remove(ownerId);
        followStates.remove(ownerId);
        // Death cooldown is recorded even when the owner is
        // offline: joining and manually recalling must not bypass
        // it. Stored health clears - the respawn after the
        // cooldown is a fresh pet at full health.
        String activeAtDeath = store.state(ownerId).activePet;
        String deadPetId = activeAtDeath;
        if (deadPetId == null || deadPetId.isEmpty()) {
            for (PetCatalog.Pet def : catalog.pets) {
                if (def.entity.equals(pet.getType().name())
                        && store.state(ownerId).pets.contains(def.id)) {
                    deadPetId = def.id;
                    break;
                }
            }
        }
        if (deadPetId != null && !deadPetId.isEmpty()) {
            petDeathPet.put(ownerId, deadPetId);
            petDeathReadyAt.put(ownerId, Long.valueOf(
                    System.currentTimeMillis()
                            + settings.petRespawnCooldownSeconds * 1000L));
            Map<String, Double> byPet = petHealth.get(ownerId);
            if (byPet != null) byPet.remove(deadPetId);
        }
        Player ownerPlayer = Bukkit.getPlayer(ownerId);
        if (ownerPlayer != null) {
            send(ownerPlayer, "pet-died",
                    "name", pet.getCustomName() == null
                            ? pet.getType().name() : pet.getCustomName(),
                    "item", pet.getType().name(),
                    "seconds", String.valueOf(
                            settings.petRespawnCooldownSeconds),
                    "price", "0", "amount", "1");
            if (deadPetId != null && deadPetId.equals(activeAtDeath)) {
                scheduleRespawn(ownerId, deadPetId,
                        settings.petRespawnCooldownSeconds * 20L);
            }
        }
    }
    private void reconcilePets(Player player) {
        UUID known = petEntities.get(player.getUniqueId());
        // A pet dismissed/quit while its chunk was unloaded could
        // not be removed then; do not adopt that ghost on join
        // when no pet is active (or a different pet is): remove
        // it, and onJoin spawns the active pet fresh.
        PetStore.State state = store.state(player.getUniqueId());
        PetCatalog.Pet active = state.activePet.isEmpty()
                ? null : catalog.pet(state.activePet);
        for (World world : Bukkit.getWorlds()) {
            for (LivingEntity e : world.getLivingEntities()) {
                String owner = e.getPersistentDataContainer()
                        .get(PET_KEY, PersistentDataType.STRING);
                if (owner == null
                        || !owner.equals(player.getUniqueId().toString())) continue;
                if (active == null
                        || !e.getType().name().equals(active.entity)) {
                    e.remove();
                    continue;
                }
                if (known == null) {
                    known = e.getUniqueId();
                    petEntities.put(player.getUniqueId(), known);
                    // Adopted ghost gets current flags/name/goals removed.
                    applyPetFlags(e, player,
                            PetText.strip(PetText.color(active.name)));
                } else if (!known.equals(e.getUniqueId())) {
                    // Duplicate ghost: its health can only lower
                    // the stored health, never heal the real pet.
                    if (!e.isDead()) {
                        rememberHealthMin(player.getUniqueId(),
                                active.id, e.getHealth());
                    }
                    e.remove();
                }
            }
        }
    }
    /** Remove stale duplicate pets when their chunk loads. */
    public void onChunkLoad(org.bukkit.Chunk chunk) {
        for (org.bukkit.entity.Entity e : chunk.getEntities()) {
            UUID owner = petOwner(e);
            if (owner == null) continue;
            UUID known = petEntities.get(owner);
            if (known == null) {
                // Owner offline or pet dismissed: stale copy,
                // remove. Keep its health (minimum) so the next
                // recall is not a heal.
                if (e instanceof LivingEntity && !e.isDead()) {
                    rememberHealthMin(owner,
                            store.state(owner).activePet,
                            ((LivingEntity) e).getHealth());
                }
                e.remove();
            } else if (!known.equals(e.getUniqueId())) {
                e.remove();
            }
        }
    }
    public void onJoin(Player player) {
        reconcilePets(player);
        PetStore.State state = store.state(player.getUniqueId());
        if (!state.activePet.isEmpty()
                && !petEntities.containsKey(player.getUniqueId())
                && featureOn(player)) {
            PetCatalog.Pet pet = catalog.pet(state.activePet);
            if (pet == null) return;
            long cooldownLeft = deathCooldownSecondsLeft(player, pet);
            if (cooldownLeft > 0) {
                // Still on death cooldown: respawn when it ends,
                // not on join.
                scheduleRespawn(player.getUniqueId(), pet.id,
                        cooldownLeft * 20L);
            } else {
                // Announce + sound: he must know it spawned
                // (and it spawns in view, front-right).
                callPet(player, pet, true);
            }
        }
    }
    public void onQuit(Player player) {
        dismissPet(player, false);
        lastAction.remove(player.getUniqueId());
    }
    public void shutdown() {
        stopTasks();
        for (UUID entityId : petEntities.values()) {
            Entity e = Bukkit.getEntity(entityId);
            if (e != null) e.remove();
        }
        petEntities.clear();
        lastAction.clear();
        petDeathPet.clear();
        petDeathReadyAt.clear();
        petHealth.clear();
        lastResummonAttempt.clear();
        followStates.clear();
    }
    // ---------- per-player toggles + follow/particles ----------
    public boolean noiseOn(UUID uuid) {
        PetStore.State state = store.peekState(uuid);
        if (state == null || state.noiseOn < 0) {
            return settings.noiseDefaultOn;
        }
        return state.noiseOn == 1;
    }
    public boolean particlesOn(UUID uuid) {
        PetStore.State state = store.peekState(uuid);
        if (state == null || state.particlesOn < 0) {
            return settings.particlesEnabled;
        }
        return state.particlesOn == 1;
    }
    /** Toggle pet noise for this player; applies to the live pet. */
    public boolean toggleNoise(Player player) {
        PetStore.State state = store.state(player.getUniqueId());
        state.noiseOn = noiseOn(player.getUniqueId()) ? 0 : 1;
        store.saveState(player.getUniqueId());
        Entity e = activeEntity(player.getUniqueId());
        if (e != null) e.setSilent(state.noiseOn == 0);
        // One line: both toggle states, always.
        send(player, state.noiseOn == 1
                ? "pet-noise-on" : "pet-noise-off",
                "particles", particlesOn(player.getUniqueId())
                        ? "&aON" : "&cOFF");
        return state.noiseOn == 1;
    }
    /** Toggle pet particles for this player. */
    public boolean toggleParticles(Player player) {
        PetStore.State state = store.state(player.getUniqueId());
        state.particlesOn = particlesOn(player.getUniqueId()) ? 0 : 1;
        store.saveState(player.getUniqueId());
        send(player, state.particlesOn == 1
                ? "pet-particles-on" : "pet-particles-off",
                "noise", noiseOn(player.getUniqueId())
                        ? "&aON" : "&cOFF");
        return state.particlesOn == 1;
    }
    private Entity activeEntity(UUID owner) {
        UUID id = petEntities.get(owner);
        return id == null ? null : Bukkit.getEntity(id);
    }

    private int followTaskId = -1;
    private long tickCount = 0L;
    /** Start the follow + particle task (every tick). */
    public void startTasks() {
        if (followTaskId >= 0) return;
        followTaskId = Bukkit.getScheduler().runTaskTimer(plugin,
                new Runnable() {
            public void run() { tickPets(); }
        }, 1L, 1L).getTaskId();
    }
    public void stopTasks() {
        if (followTaskId >= 0) {
            Bukkit.getScheduler().cancelTask(followTaskId);
            followTaskId = -1;
        }
    }

    private static double magnitude(double x, double y, double z) {
        return Math.sqrt(x * x + y * y + z * z);
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    /** Cap a velocity vector's magnitude, in place. */
    private static void capMagnitude(double[] v, double max) {
        double mag = magnitude(v[0], v[1], v[2]);
        if (mag > max && mag > 0.0) {
            double f = max / mag;
            v[0] *= f; v[1] *= f; v[2] *= f;
        }
    }

    /**
     * Step assist: a grounded pet whose desired horizontal
     * speed is real, with a solid block ahead at feet level
     * (top more than a 0.6 step above its feet, so stairs
     * and slabs do not trigger it), free space above that
     * block and headroom, jumps with vy 0.42. Also jumps
     * when the anchor ground is one block higher and the pet
     * is close to the step. This is the pet's own jump: an
     * owner jump never lifts a ground pet.
     */
    private boolean stepAssist(Player owner, LivingEntity pet,
                               org.bukkit.Location at,
                               double[] desired, double[] target) {
        if (!pet.isOnGround() || pet.isInWater()) return false;
        double speed = Math.hypot(desired[0], desired[2]);
        if (speed <= 0.08) return false;
        World world = pet.getWorld();
        int feetY = (int) Math.floor(at.getY());
        double aheadX = at.getX() + desired[0] / speed * 0.6;
        double aheadZ = at.getZ() + desired[2] / speed * 0.6;
        org.bukkit.block.Block ahead = world.getBlockAt(
                (int) Math.floor(aheadX), feetY,
                (int) Math.floor(aheadZ));
        if (ahead.getType().isSolid()
                && ahead.getBoundingBox().getMaxY()
                        > at.getY() + 0.6
                && !solidAt(world, aheadX, at.getY() + 1.0, aheadZ)
                && !solidAt(world, at.getX(), at.getY() + 1.0,
                        at.getZ())) {
            return true;
        }
        double ownerY = owner.getLocation().getY();
        double distAnchor = Math.hypot(target[0] - at.getX(),
                target[2] - at.getZ());
        return ownerY - at.getY() > 0.5
                && ownerY - at.getY() <= 1.5
                && distAnchor < 1.2
                && solidAt(world, target[0], ownerY - 1.0,
                        target[2])
                && !solidAt(world, target[0], ownerY, target[2]);
    }

    /**
     * Natural velocity follow, every tick. The anchor yaw
     * arcs toward the owner at anchor-turn-speed; hover Y
     * comes from a low-pass filtered owner Y held through a
     * jump arc; desired velocity is proportional to anchor
     * error plus the anchor's own velocity (feed-forward, so
     * walk/sprint leave no steady lag), capped, then
     * acceleration-clamped from the commanded velocity.
     * Ground pets keep their own Y via gravity (step assist
     * jumps one block; in water they swim to filtered
     * ownerY-0.2), flyer/axolotl use the full 3D controller.
     * Teleport only past teleport-distance, on world change
     * or stuck rescue, always with a particle+sound cue.
     */
    void tickPets() {
        tickCount++;
        boolean particleTick = settings.particleCount > 0
                && tickCount % Math.max(1L,
                        settings.particleIntervalTicks) == 0;
        for (Map.Entry<UUID, UUID> entry
                : new ArrayList<Map.Entry<UUID, UUID>>(
                        petEntities.entrySet())) {
            Player owner = Bukkit.getPlayer(entry.getKey());
            Entity e = Bukkit.getEntity(entry.getValue());
            if (owner == null) continue;
            if (e == null || e.isDead() || !e.isValid()) {
                // Entity gone (despawn/chunk unload/removed):
                // drop the stale handle; the resummon scan
                // below brings the active pet back at the
                // anchor. Never silent loss.
                petEntities.remove(entry.getKey());
                followStates.remove(entry.getKey());
                continue;
            }
            if (owner.isDead()) continue;
            if (!(e instanceof LivingEntity)) continue;
            LivingEntity living = (LivingEntity) e;
            if (settings.followEnabled) {
                followTick(owner, living);
            }
            if (particleTick && particlesOn(entry.getKey())
                    && e.isValid()) {
                e.getWorld().spawnParticle(settings.particleType,
                        e.getLocation().clone().add(0, 1, 0),
                        settings.particleCount, 0.3, 0.3, 0.3, 0.0);
            }
        }
        resummonMissing();
    }

    private void followTick(Player owner, LivingEntity pet) {
        // Re-assert goal-free AI: another plugin / chunk
        // reload must never hand the pet back to vanilla
        // goals. AI itself stays on for animation/physics.
        if (!pet.hasAI()) pet.setAI(true);
        if (pet instanceof Mob) {
            Mob mob = (Mob) pet;
            if (mob.isAware() || mob.getTarget() != null) {
                removeGoals(mob);
                mob.setAware(false);
                mob.setTarget(null);
            }
        }
        org.bukkit.Location ownerAt = owner.getLocation();
        org.bukkit.Location at = pet.getLocation();
        FollowState state = followStates.get(owner.getUniqueId());
        if (state == null) {
            state = new FollowState();
            followStates.put(owner.getUniqueId(), state);
        }
        if (state.kind < 0 || !pet.getUniqueId().equals(
                state.petId)) {
            state.kind = PetMath.kindOf(pet.getType().name());
            state.petId = pet.getUniqueId();
        }
        int kind = state.kind;
        if (!state.init) {
            state.init = true;
            state.anchorYaw = ownerAt.getYaw();
            state.filteredY = ownerAt.getY();
            state.prevOwnerX = ownerAt.getX();
            state.prevOwnerY = ownerAt.getY();
            state.prevOwnerZ = ownerAt.getZ();
            state.lastX = at.getX();
            state.lastY = at.getY();
            state.lastZ = at.getZ();
            org.bukkit.util.Vector v = pet.getVelocity();
            state.velX = v.getX();
            state.velY = v.getY();
            state.velZ = v.getZ();
        }
        double ownerSpeed = magnitude(
                ownerAt.getX() - state.prevOwnerX,
                ownerAt.getY() - state.prevOwnerY,
                ownerAt.getZ() - state.prevOwnerZ);
        state.prevOwnerX = ownerAt.getX();
        state.prevOwnerY = ownerAt.getY();
        state.prevOwnerZ = ownerAt.getZ();
        state.stillTicks = ownerSpeed < 0.01
                ? state.stillTicks + 1 : 0L;
        boolean flying = owner.isFlying() || owner.isGliding();
        if (owner.isOnGround() || owner.isInWater() || flying
                || owner.isInsideVehicle()) {
            state.airborneTicks = 0L;
        } else {
            state.airborneTicks++;
        }
        // Filtered owner Y: held through a jump-like airborne
        // arc (brief, small, not a long fall) so hover targets
        // barely move; rate 0.03/tick normally, 0.06 while
        // the owner flies/glides so it can follow a climb,
        // 0.15 when far below/above after a long fall.
        double yDiff = ownerAt.getY() - state.filteredY;
        boolean jumpHold = state.airborneTicks > 0
                && state.airborneTicks <= 15 && !flying
                && !owner.isInWater() && Math.abs(yDiff) <= 1.6
                && owner.getFallDistance() <= 2.0f;
        if (!jumpHold) {
            double maxRate = flying ? 0.06
                    : Math.abs(yDiff) > 2.5 ? 0.15 : 0.03;
            state.filteredY = PetMath.filterY(state.filteredY,
                    ownerAt.getY(), settings.followYFilter,
                    maxRate);
        }
        state.anchorYaw = PetMath.anchorYawStep(state.anchorYaw,
                ownerAt.getYaw(), settings.followAnchorTurnSpeed);
        double[] target = anchorTarget(owner, ownerAt,
                state.anchorYaw, kind, state.filteredY, tickCount,
                state);
        boolean ground = kind == PetMath.KIND_GROUND;
        double maxSpeed = ground ? settings.followMaxSpeed
                : settings.followFlyerSpeed;
        double[] anchorVel = new double[] { 0.0, 0.0, 0.0 };
        if (state.anchorInit) {
            anchorVel[0] = target[0] - state.prevAnchorX;
            anchorVel[1] = ground ? 0.0
                    : target[1] - state.prevAnchorY;
            anchorVel[2] = target[2] - state.prevAnchorZ;
            capMagnitude(anchorVel, maxSpeed);
        }
        state.anchorInit = true;
        state.prevAnchorX = target[0];
        state.prevAnchorY = target[1];
        state.prevAnchorZ = target[2];

        boolean sameWorld = pet.getWorld().equals(owner.getWorld());
        double distOwner = sameWorld
                ? at.distance(ownerAt) : 999.0;
        if (!sameWorld || PetMath.teleportNeeded(distOwner,
                settings.followTeleportDistance)) {
            teleportToAnchor(owner, pet, kind, true);
            return;
        }

        double distAnchor = ground
                ? Math.hypot(target[0] - at.getX(),
                        target[2] - at.getZ())
                : magnitude(target[0] - at.getX(),
                        target[1] - at.getY(),
                        target[2] - at.getZ());
        // Sit: stand the tick the owner moves or the pet must
        // move; while sitting, velocity is zero.
        if (state.sitting) {
            if (ownerSpeed > 0.05 || distAnchor > 0.6 || !ground) {
                state.sitting = false;
                if (pet instanceof org.bukkit.entity.Sittable) {
                    ((org.bukkit.entity.Sittable) pet)
                            .setSitting(false);
                }
            } else {
                state.velX = 0.0; state.velY = 0.0; state.velZ = 0.0;
                pet.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
                facePet(owner, pet, at, ownerAt, state, kind, true);
                state.lastX = at.getX();
                state.lastY = at.getY();
                state.lastZ = at.getZ();
                state.stuckTicks = 0L;
                return;
            }
        } else if (ground
                && pet instanceof org.bukkit.entity.Sittable
                && PetMath.shouldSit(state.stillTicks,
                        settings.followSitAfterSeconds * 20L,
                        Math.hypot(state.velX, state.velZ),
                        distAnchor)) {
            state.sitting = true;
            ((org.bukkit.entity.Sittable) pet).setSitting(true);
            state.velX = 0.0; state.velY = 0.0; state.velZ = 0.0;
            pet.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
            facePet(owner, pet, at, ownerAt, state, kind, true);
            return;
        }

        // Inside the settle radius the correction is zero;
        // when the owner is still the radius shrinks so the
        // pet centres on the anchor (a deadband-edge stop can
        // sit past the 51-degree cone edge) before sitting.
        double settle = ownerSpeed < 0.01
                ? Math.min(settings.followSettleRadius, 0.08)
                : settings.followSettleRadius;
        double gain = ground ? 0.18 : 0.12;
        // Flyer accel 0.05 at the default follow.accel 0.08.
        double accel = ground ? settings.followAccel
                : settings.followAccel * 0.625;
        boolean petInWater = pet.isInWater();
        double[] desired;
        if (ground && !petInWater) {
            desired = PetMath.desiredVelocity(
                    at.getX(), 0.0, at.getZ(),
                    target[0], 0.0, target[2],
                    gain, maxSpeed, settle);
            desired[0] += anchorVel[0];
            desired[2] += anchorVel[2];
            double horiz = Math.hypot(desired[0], desired[2]);
            if (horiz > maxSpeed && horiz > 0.0) {
                desired[0] *= maxSpeed / horiz;
                desired[2] *= maxSpeed / horiz;
            }
            // Preserve vertical velocity: gravity/jump own Y.
            state.velY = pet.getVelocity().getY();
            desired[1] = state.velY;
        } else if (ground) {
            // Ground pet in water swims: gravity off, target
            // filtered ownerY-0.2. Same proportional +
            // feed-forward desired velocity, accel-clamped
            // every tick: smooth swim, no burst pushes on
            // entering/leaving water (vy changes by at most
            // follow.accel per tick).
            desired = PetMath.desiredVelocity(
                    at.getX(), at.getY(), at.getZ(),
                    target[0], state.filteredY - 0.2, target[2],
                    gain, maxSpeed, settle);
            desired[0] += anchorVel[0];
            desired[2] += anchorVel[2];
            capMagnitude(desired, maxSpeed);
        } else {
            desired = PetMath.desiredVelocity(
                    at.getX(), at.getY(), at.getZ(),
                    target[0], target[1], target[2],
                    gain, maxSpeed, settle);
            desired[0] += anchorVel[0];
            desired[1] += anchorVel[1];
            desired[2] += anchorVel[2];
            capMagnitude(desired, maxSpeed);
        }
        // Separation: owner backed into the pet, yield aside.
        double ownerDx = at.getX() - ownerAt.getX();
        double ownerDz = at.getZ() - ownerAt.getZ();
        double distOwnerXZ = Math.hypot(ownerDx, ownerDz);
        if (distOwnerXZ < 1.2) {
            double awayX, awayZ;
            if (distOwnerXZ > 1e-6) {
                awayX = ownerDx / distOwnerXZ;
                awayZ = ownerDz / distOwnerXZ;
            } else {
                double[] off = PetMath.anchorOffset(
                        state.anchorYaw, 1.0, 0.0);
                awayX = off[0]; awayZ = off[1];
            }
            double push = 0.20 * (1.2 - distOwnerXZ) / 1.2;
            desired[0] += awayX * push;
            desired[2] += awayZ * push;
            if (ground && !petInWater) {
                double horiz = Math.hypot(desired[0], desired[2]);
                if (horiz > maxSpeed && horiz > 0.0) {
                    desired[0] *= maxSpeed / horiz;
                    desired[2] *= maxSpeed / horiz;
                }
            } else {
                capMagnitude(desired, maxSpeed);
            }
        }
        double[] next = PetMath.clampAccel(
                state.velX, state.velY, state.velZ,
                desired[0], desired[1], desired[2], accel);
        if (ground && !petInWater
                && stepAssist(owner, pet, at, desired, target)) {
            next[1] = 0.42;
        }
        boolean gravity = ground && !petInWater;
        if (pet.hasGravity() != gravity) pet.setGravity(gravity);
        state.velX = next[0];
        state.velY = next[1];
        state.velZ = next[2];
        pet.setVelocity(new org.bukkit.util.Vector(
                next[0], next[1], next[2]));
        facePet(owner, pet, at, ownerAt, state, kind, false);

        // Stuck rescue: wants to move, barely displaced for
        // 60 ticks, owner far: teleport to the anchor.
        double displacement = magnitude(at.getX() - state.lastX,
                at.getY() - state.lastY, at.getZ() - state.lastZ);
        state.lastX = at.getX();
        state.lastY = at.getY();
        state.lastZ = at.getZ();
        double desiredSpeed = ground && !petInWater
                ? Math.hypot(desired[0], desired[2])
                : magnitude(desired[0], desired[1], desired[2]);
        if (desiredSpeed > 0.15 && displacement < 0.02
                && distOwner > 5.0) {
            state.stuckTicks++;
        } else {
            state.stuckTicks = 0L;
        }
        if (state.stuckTicks >= 60L) {
            teleportToAnchor(owner, pet, kind, true);
        }
    }

    /**
     * Facing: turn at follow.turn-speed toward the velocity
     * direction while moving, else toward the owner. Pitch:
     * ground 0 while moving, gentle toward the owner's eye
     * when idle/sitting (clamped +-20); flyer/swimmer slight
     * pitch from vertical velocity (clamped +-20).
     */
    private void facePet(Player owner, LivingEntity pet,
                         org.bukkit.Location at,
                         org.bukkit.Location ownerAt,
                         FollowState state, int kind,
                         boolean sitting) {
        double speedH = Math.hypot(state.velX, state.velZ);
        double targetYaw = !sitting && speedH > 0.03
                ? PetMath.yawTowards(state.velX, state.velZ)
                : PetMath.yawTowards(ownerAt.getX() - at.getX(),
                        ownerAt.getZ() - at.getZ());
        double yaw = PetMath.turnYaw(at.getYaw(), targetYaw,
                settings.followTurnSpeed);
        double pitch;
        if (kind == PetMath.KIND_GROUND) {
            if (!sitting && speedH > 0.03) {
                pitch = 0.0;
            } else {
                double distXZ = Math.hypot(
                        ownerAt.getX() - at.getX(),
                        ownerAt.getZ() - at.getZ());
                double eyeY = ownerAt.getY()
                        + owner.getEyeHeight();
                pitch = clamp(-Math.toDegrees(Math.atan2(
                        eyeY - (at.getY() + 0.5),
                        Math.max(0.1, distXZ))), -20.0, 20.0);
            }
        } else {
            pitch = clamp(-state.velY * 30.0, -20.0, 20.0);
        }
        pet.setRotation((float) yaw, (float) pitch);
    }

    /**
     * Auto-resummon scan (once a second): every online owner
     * whose active pet has no live entity gets it back at the
     * visible anchor, announced. Death cooldown and feature/
     * world gates still apply; attempts throttled to 5s per
     * owner so a failing spawn cannot spam.
     */
    private void resummonMissing() {
        if (tickCount % 20L != 0L) return;
        long now = System.currentTimeMillis();
        for (Player owner : Bukkit.getOnlinePlayers()) {
            if (owner.isDead()) continue;
            PetStore.State state = store.peekState(
                    owner.getUniqueId());
            String active = state == null ? "" : state.activePet;
            PetCatalog.Pet pet = active == null
                    || active.isEmpty() ? null : catalog.pet(active);
            Entity e = activeEntity(owner.getUniqueId());
            boolean live = e != null && !e.isDead() && e.isValid();
            long cooldown = pet == null ? 0L
                    : deathCooldownSecondsLeft(owner, pet);
            if (!PetMath.shouldResummon(pet != null, live,
                    featureOn(owner), cooldown)) continue;
            Long last = lastResummonAttempt.get(
                    owner.getUniqueId());
            if (last != null && now - last.longValue() < 5000L) {
                continue;
            }
            lastResummonAttempt.put(owner.getUniqueId(),
                    Long.valueOf(now));
            petEntities.remove(owner.getUniqueId());
            callPet(owner, pet, true);
        }
    }

    /** pets_owned, pets_owned_list, pet_active, pet_active_name or null. */
    public String placeholderValue(UUID uuid, String key) {
        if (uuid == null || key == null) return null;
        String k = key.trim().toLowerCase(java.util.Locale.ROOT);
        for (String prefix : new String[]{"%lotuspets_", "%lotusshop_"}) {
            if (k.startsWith(prefix) && k.endsWith("%")) {
                k = k.substring(prefix.length(), k.length() - 1);
            }
        }
        for (String prefix : new String[]{"lotuspets_", "lotusshop_"}) {
            if (k.startsWith(prefix)) k = k.substring(prefix.length());
        }
        PetStore.State state = store.peekState(uuid);
        // Catalog-filtered, same count the GUI header shows
        // (stored ids removed from config do not inflate it).
        java.util.Set<String> owned = new java.util.HashSet<String>();
        if (state != null) {
            for (PetCatalog.Pet def : catalog.pets) {
                if (state.pets.contains(def.id)) owned.add(def.id);
            }
        }
        if (k.equals("pets_owned")) {
            return String.valueOf(owned.size());
        }
        if (k.equals("pets_owned_list")) {
            return joinSorted(owned);
        }
        String active = state == null ? "" : state.activePet;
        if (k.equals("pet_active")) return active == null ? "" : active;
        if (k.equals("pet_active_name")) {
            PetCatalog.Pet activePet = catalog.pet(active);
            return activePet == null ? ""
                    : PetText.strip(PetText.color(activePet.name));
        }
        return null;
    }
    private static String joinSorted(Set<String> set) {
        List<String> list = new ArrayList<String>(set);
        Collections.sort(list);
        StringBuilder sb = new StringBuilder();
        for (String s : list) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(s);
        }
        return sb.toString();
    }
}
