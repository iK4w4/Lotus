package io.github.ik4w4.lotus.pets;

/**
 * Pure pet math + interaction-guard decisions, compile-shared by
 * Paper and the Fabric/NeoForge port so both enforce one rule set.
 * No Bukkit, unit-tested by PetsLogicTest.
 */
public final class PetMath {
    private PetMath() { }

    /** Milliseconds until a dead pet may be called again, 0 = ready. */
    public static long cooldownRemainingMs(long readyAtMs, long nowMs) {
        return Math.max(0L, readyAtMs - nowMs);
    }

    /** Whole seconds left on the cooldown, rounded up for display. */
    public static long cooldownRemainingSeconds(long readyAtMs,
                                                long nowMs) {
        long left = cooldownRemainingMs(readyAtMs, nowMs);
        return left <= 0 ? 0L : (left + 999L) / 1000L;
    }

    /**
     * Health a recalled pet spawns with: its stored health from
     * when it was dismissed/switched/quit, clamped to (0, max].
     * Dismiss + recall is never a heal. A missing/non-positive
     * stored value (new pet, death respawn) means full health.
     * A stored value at or below 0 is never restored as-is:
     * setHealth(0) would kill the fresh pet.
     */
    public static double restoredHealth(double storedHealth,
                                        double maxHealth) {
        if (!(maxHealth > 0)) return 0.0;
        if (!(storedHealth > 0)) return maxHealth;
        return Math.min(storedHealth, maxHealth);
    }

    // ---------- interaction guards (Paper = Fabric = NeoForge) ----------
    /**
     * Direct interaction with a cosmetic pet is always cancelled,
     * owner included, whatever is held: bucket (axolotl/fish mints
     * a sellable bucket per call), leash, name tag, milk/shear/
     * stew/honey, feed/breed, dye, ride, storage, sit toggle and
     * the allay amethyst-shard duplication. Control is GUI +
     * commands only. There is no owner exception.
     */
    public static boolean interactCancelled(boolean targetIsPet) {
        return targetIsPet;
    }

    /** Leashing a cosmetic pet is always cancelled, owner included. */
    public static boolean leashCancelled(boolean targetIsPet) {
        return targetIsPet;
    }

    /**
     * Damage TO a pet: invulnerable (default) cancels every cause
     * (player, mob, environment, void). With invulnerable off,
     * player-caused damage is still cancelled unless friendly-fire
     * is on; player-caused = direct player, player projectile,
     * player-primed TNT, ender crystal (any), or a tameable owned
     * by a player. Mob/environment damage then lands.
     */
    public static boolean damageToPetCancelled(boolean invulnerable,
                                               boolean friendlyFire,
                                               boolean playerCaused) {
        if (invulnerable) return true;
        return playerCaused && !friendlyFire;
    }

    /**
     * Damage BY a pet is always cancelled (melee or its own
     * projectile): cosmetic pets never fight, whatever the target
     * and whatever the invulnerable/friendly-fire settings.
     */
    public static boolean damageByPetCancelled(boolean damagerIsPet,
                                               boolean shooterIsPet) {
        return damagerIsPet || shooterIsPet;
    }

    // ---------- anchor-follow motion (Paper = Fabric = NeoForge) --
    // Natural velocity follow: entity AI stays ON (limb, wing
    // and physics tick alive) with every vanilla goal removed
    // and awareness off, so no wander, flee, hunt, breed-seek
    // or water-seek goal can run and the pet cannot escape.
    // Lotus sets a velocity toward a smoothed anchor beside
    // the owner every tick; it never teleports the pet along
    // (teleport is rescue/recall/spawn only).
    public static final int KIND_GROUND = 0;
    public static final int KIND_FLYER = 1;
    public static final int KIND_SWIMMER = 2;

    /** Motion kind by entity type name; unknown types are ground. */
    public static int kindOf(String entity) {
        if (entity == null) return KIND_GROUND;
        String e = entity.trim().toUpperCase(java.util.Locale.ROOT);
        if (e.equals("AXOLOTL") || e.equals("COD")
                || e.equals("SALMON") || e.equals("TROPICAL_FISH")
                || e.equals("PUFFERFISH") || e.equals("TADPOLE")
                || e.equals("DOLPHIN") || e.equals("SQUID")
                || e.equals("GLOW_SQUID") || e.equals("TURTLE")) {
            return KIND_SWIMMER;
        }
        if (e.equals("PARROT") || e.equals("ALLAY")
                || e.equals("BAT") || e.equals("BEE")
                || e.equals("BLAZE") || e.equals("GHAST")
                || e.equals("PHANTOM") || e.equals("VEX")
                || e.equals("WITHER") || e.equals("ENDER_DRAGON")) {
            return KIND_FLYER;
        }
        return KIND_GROUND;
    }

    /**
     * Anchor height above the owner's (filtered) feet.
     * Flyers hover at follow.hover; the axolotl hovers at
     * follow.swim-hover on land and floats at +0.1 in water
     * beside a swimming owner. Ground pets return 0 on land
     * (their Y is their own ground via gravity, never the
     * owner's jump arc) and -0.2 in water (swim target).
     * ownerAirborne no longer lifts a ground pet: it runs
     * below a flying owner until the teleport rescue.
     */
    public static double hoverHeight(int kind, boolean ownerInWater,
                                     boolean ownerAirborne,
                                     double flyerHover,
                                     double swimmerHover) {
        if (kind == KIND_FLYER) return flyerHover;
        if (kind == KIND_SWIMMER) {
            return ownerInWater ? 0.1 : swimmerHover;
        }
        return ownerInWater ? -0.2 : 0.0;
    }

    /**
     * Anchor XZ offset: right + FORWARD from owner yaw
     * (degrees). Forward is positive in front of the owner:
     * the pet sits front-right, inside the first-person view
     * cone. (The old right+back anchor put it 132 degrees off
     * view centre, behind the shoulder: summoned but unseen.)
     */
    public static double[] anchorOffset(double yawDegrees,
                                        double right, double forward) {
        double yaw = Math.toRadians(yawDegrees);
        // Forward (-sin, cos), right (-cos, -sin).
        return new double[] {
            -Math.sin(yaw) * forward - Math.cos(yaw) * right,
            Math.cos(yaw) * forward - Math.sin(yaw) * right };
    }

    /** Horizontal owner-to-anchor distance (blocks). */
    public static double anchorDistance(double right, double forward) {
        return Math.sqrt(right * right + forward * forward);
    }

    /**
     * Bearing of the anchor from view centre, degrees, positive
     * = right. 0 is dead ahead, 90 is beside, over 90 is behind
     * the shoulder and invisible in first person. Default
     * right 1.65 / forward 1.65 = 45 degrees at 2.33 blocks,
     * peripheral inside the 51-degree half-FOV of FOV 70 at
     * 16:9, clear of the crosshair.
     */
    public static double anchorBearingDegrees(double right,
                                              double forward) {
        return Math.toDegrees(Math.atan2(right, forward));
    }

    /** True when the anchor sits inside the visible cone. */
    public static boolean anchorVisible(double right, double forward,
                                        double maxBearingDegrees) {
        return forward > 0
                && Math.abs(anchorBearingDegrees(right, forward))
                        <= maxBearingDegrees;
    }

    /**
     * Auto-resummon decision: an active pet with no live entity
     * (died, despawned, chunk-unloaded, removed by another
     * plugin) comes back at the anchor, unless the feature is
     * off for the owner or the death cooldown is still running.
     * No silent loss while the summoned state persists.
     */
    public static boolean shouldResummon(boolean hasActivePet,
                                         boolean hasLiveEntity,
                                         boolean featureOn,
                                         long deathCooldownLeftSeconds) {
        return hasActivePet && !hasLiveEntity && featureOn
                && deathCooldownLeftSeconds <= 0;
    }

    /**
     * Proportional desired velocity from (px,py,pz) toward
     * (tx,ty,tz): gain * error, magnitude capped at maxSpeed
     * (blocks/tick), exactly zero inside settleRadius so a
     * settled pet holds still instead of jittering. The
     * caller adds the anchor's own velocity (feed-forward)
     * and re-caps, so a walking/sprinting owner does not
     * leave a steady-state lag of speed/gain behind.
     */
    public static double[] desiredVelocity(double px, double py,
            double pz, double tx, double ty, double tz,
            double gain, double maxSpeed, double settleRadius) {
        double dx = tx - px, dy = ty - py, dz = tz - pz;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (!(dist > settleRadius) || dist == 0.0) {
            return new double[] { 0.0, 0.0, 0.0 };
        }
        double vx = dx * gain, vy = dy * gain, vz = dz * gain;
        double speed = Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (speed > maxSpeed && speed > 0.0) {
            double f = maxSpeed / speed;
            vx *= f; vy *= f; vz *= f;
        }
        return new double[] { vx, vy, vz };
    }

    /**
     * Limit the change from current velocity (vx,vy,vz) to
     * desired (dvx,dvy,dvz) to maxAccel magnitude per tick:
     * the pet accelerates and brakes smoothly, never snaps
     * to a new velocity in one tick.
     */
    public static double[] clampAccel(double vx, double vy,
            double vz, double dvx, double dvy, double dvz,
            double maxAccel) {
        double dx = dvx - vx, dy = dvy - vy, dz = dvz - vz;
        double mag = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (mag > maxAccel && mag > 0.0) {
            double f = maxAccel / mag;
            dx *= f; dy *= f; dz *= f;
        }
        return new double[] { vx + dx, vy + dy, vz + dz };
    }

    /**
     * Low-pass owner Y for hover targets: move alpha of the
     * remaining gap, at most maxRate blocks per tick. A jump
     * arc is also held out by the caller while the owner is
     * briefly airborne, so the target barely moves.
     */
    public static double filterY(double filtered, double ownerY,
                                 double alpha, double maxRate) {
        double delta = (ownerY - filtered) * alpha;
        if (delta > maxRate) delta = maxRate;
        if (delta < -maxRate) delta = -maxRate;
        return filtered + delta;
    }

    /**
     * One smoothed anchor-yaw step toward the owner's yaw, at
     * most maxTurn degrees: the anchor arcs around on a turn
     * instead of whipping rigidly with the camera.
     */
    public static double anchorYawStep(double anchorYaw,
                                       double ownerYaw,
                                       double maxTurn) {
        return turnYaw(anchorYaw, ownerYaw, maxTurn);
    }

    /**
     * Push a follow target out of the owner's personal space:
     * if (tx,tz) is within minSep of the owner (ox,oz), move
     * it radially out to exactly minSep. A target on the
     * owner exactly is pushed +X. Returns {x, z}.
     */
    public static double[] separationTarget(double ox, double oz,
            double tx, double tz, double minSep) {
        double dx = tx - ox, dz = tz - oz;
        double dist = Math.sqrt(dx * dx + dz * dz);
        if (dist >= minSep) return new double[] { tx, tz };
        if (dist < 1e-9) return new double[] { ox + minSep, oz };
        double f = minSep / dist;
        return new double[] { ox + dx * f, oz + dz * f };
    }

    /**
     * Sit decision: owner still for sitAfterTicks (0 = never),
     * pet itself slow and settled near its anchor. The caller
     * stands the pet the tick the owner moves or it must move.
     */
    public static boolean shouldSit(long ownerStillTicks,
            long sitAfterTicks, double petSpeed,
            double distToAnchor) {
        return sitAfterTicks > 0
                && ownerStillTicks >= sitAfterTicks
                && petSpeed < 0.03
                && distToAnchor < 0.5;
    }

    /** Teleport only when truly far (or another world, caller). */
    public static boolean teleportNeeded(double dist,
                                         double threshold) {
        return dist > threshold;
    }

    /** Minecraft yaw (degrees) facing movement (dx, dz). */
    public static double yawTowards(double dx, double dz) {
        return Math.toDegrees(Math.atan2(-dx, dz));
    }

    /** Turn current yaw toward target, at most maxTurn degrees. */
    public static double turnYaw(double current, double target,
                                 double maxTurn) {
        double diff = wrapDegrees(target - current);
        double turn = Math.max(-maxTurn, Math.min(maxTurn, diff));
        return wrapDegrees(current + turn);
    }

    public static double wrapDegrees(double degrees) {
        double d = degrees % 360.0;
        if (d > 180.0) d -= 360.0;
        if (d < -180.0) d += 360.0;
        return d;
    }

    /** Gentle idle bob offset for hover kinds, 0 for ground. */
    public static double bobOffset(long tick, int kind,
                                   double amplitude, long periodTicks) {
        if (kind == KIND_GROUND || amplitude <= 0
                || periodTicks <= 0) return 0.0;
        return Math.sin(2.0 * Math.PI
                * (tick % periodTicks) / periodTicks) * amplitude;
    }

}
