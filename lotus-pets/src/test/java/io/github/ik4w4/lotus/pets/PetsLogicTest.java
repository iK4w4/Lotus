package io.github.ik4w4.lotus.pets;

import java.io.File;
import java.util.UUID;

/** Pure-logic + store/migration tests for LotusPets. */
public final class PetsLogicTest {
    private static int passed = 0, failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; }
        else { failed++; System.out.println("FAIL: " + name); }
    }
    private static void eq(String name, long expected, long actual) {
        check(name + " expected=" + expected + " actual=" + actual,
                expected == actual);
    }

    public static void main(String[] args) {
        slots();
        guiNames();
        catalogValidation();
        storeMigration();
        validate();
        petMath();
        petMotion();
        System.out.println("PetsLogicTest: " + passed + " passed, "
                + failed + " failed");
        if (failed > 0) System.exit(1);
    }

    private static void slots() {
        int[] six = PetGui.petSlots(6);
        // Spaced canonical, same as mod GUI: 20/22/24/29/31/33.
        eq("pet slots 6 first spaced", 20, six[0]);
        eq("pet slots 6 second spaced", 22, six[1]);
        eq("pet slots 6 last spaced", 33, six[5]);
        eq("pet index at slot", 5, PetGui.petIndexAt(33, 6));
        eq("pet index filler", -1, PetGui.petIndexAt(21, 6));
        eq("pet slots capped", 28, PetGui.petSlots(99).length);
        eq("pet slots empty", 0, PetGui.petSlots(0).length);
        int[] one = PetGui.petSlots(1);
        eq("pet slots 1 centred", 22, one[0]);
        check("desc wraps <=28", PetGui.wrapDesc(
                "a very long cosmetic pet description that keeps going")
                .stream().allMatch(l -> l.length() <= 28));
        check("flyer parrot/allay only of defaults",
                PetService.isFlyerType("PARROT")
                        && PetService.isFlyerType("ALLAY")
                        && !PetService.isFlyerType("AXOLOTL")
                        && !PetService.isFlyerType("WOLF"));
        // No slot may hit frame or bottom nav 45/47/49/51/53.
        eq("pet back slot", 45, LotusRouter.BACK_SLOT);
        eq("pet close slot", 53, LotusRouter.CLOSE_SLOT);
        eq("pet noise slot", 47, PetGui.NOISE_SLOT);
        eq("pet legend slot", 49, PetGui.LEGEND_SLOT);
        eq("pet particles slot", 51, PetGui.PARTICLES_SLOT);
        for (int count = 1; count <= 28; count++) {
            for (int slot : PetGui.petSlots(count)) {
                int row = slot / 9, col = slot % 9;
                check("pet slot inner " + count + "/" + slot,
                        row >= 1 && row <= 4 && col >= 1 && col <= 7
                                && slot < 45);
            }
        }
    }

    private static void guiNames() {
        check("material water rejected",
                PetCatalog.material("WATER") == null);
        check("active pet none",
                "none".equals(PetGui.activePetName(null, "")));
        check("active pet pretty id",
                "Baby Dragon".equals(
                        PetGui.activePetName(null, "baby_dragon")));
        try {
            org.bukkit.configuration.file.FileConfiguration yml =
                    new org.bukkit.configuration.file.FileConfiguration() {
                    public String saveToString() { return ""; }
                    public void loadFromString(String s) { }
                    protected String buildHeader() { return ""; }
                };
            java.util.Map<String, Object> raw =
                    new java.util.HashMap<String, Object>();
            raw.put("id", "wolf");
            raw.put("name", "&a&lWolf Pup");
            raw.put("entity", "WOLF");
            raw.put("price", 100);
            raw.put("icon", "BONE");
            yml.set("pets.list", java.util.Arrays.asList(raw));
            PetCatalog catalog = new PetCatalog(yml,
                    java.util.logging.Logger.getLogger("test"));
            check("active pet display name",
                    "Wolf Pup".equals(
                            PetGui.activePetName(catalog, "wolf")));
            java.lang.reflect.Field defaults =
                    PetMessages.class.getDeclaredField("DEFAULTS");
            defaults.setAccessible(true);
            java.util.Map<?, ?> defMap =
                    (java.util.Map<?, ?>) defaults.get(null);
            check("storage-unavailable default",
                    String.valueOf(defMap.get("storage-unavailable"))
                            .contains("Busy"));
            check("pet-bought net signed",
                    String.valueOf(defMap.get("pet-bought"))
                            .contains("&c-{price} Coins")
                            && String.valueOf(defMap.get("pet-bought"))
                            .contains("Bal &6{balance}"));
            check("pet-none default", defMap.get("pet-none") != null);
        } catch (Throwable e) {
            check("pet gui setup " + e, false);
        }
    }

    private static void catalogValidation() {
        try {
            org.bukkit.configuration.file.FileConfiguration yml =
                    new org.bukkit.configuration.file.FileConfiguration() {
                    public String saveToString() { return ""; }
                    public void loadFromString(String s) { }
                    protected String buildHeader() { return ""; }
                };
            java.util.List<java.util.Map<String, Object>> list =
                    new java.util.ArrayList<java.util.Map<String, Object>>();
            list.add(petRow("wolf", "WOLF", 100));
            list.add(petRow("bad price", "WOLF", 100));
            list.add(petRow("comma,pet", "WOLF", 100));
            list.add(petRow("freebytypo", "WOLF", "abc"));
            list.add(petRow("decimal", "WOLF", 1.5));
            list.add(petRow("noprice", "WOLF", null));
            list.add(petRow("rock", "DROPPED_ITEM", 100));
            list.add(petRow("future", "NOT_A_REAL_ENTITY", 100));
            yml.set("pets.list", list);
            PetCatalog catalog = new PetCatalog(yml,
                    java.util.logging.Logger.getLogger("test"));
            eq("catalog keeps valid + future entity", 2,
                    catalog.pets.size());
            check("catalog wolf kept", catalog.pet("wolf") != null);
            check("catalog malformed price not free",
                    catalog.pet("freebytypo") == null
                            && catalog.pet("decimal") == null
                            && catalog.pet("noprice") == null);
            check("catalog bad id skipped",
                    catalog.pet("comma,pet") == null);
            check("catalog non-living skipped",
                    catalog.pet("rock") == null);
            yml.set("pets.particles.type", "DUST");
            yml.set("gui.sounds.click.sound", "none");
            PetSettings settings = new PetSettings(yml,
                    java.util.logging.Logger.getLogger("test"));
            check("particle needing data falls back",
                    settings.particleType
                            == org.bukkit.Particle.HEART);
            check("sound none mutes",
                    settings.sound("click").sound == null);
            check("noise default off", !settings.noiseDefaultOn);
            check("nameplate always-on default",
                    settings.petNameVisible);
            check("follow defaults canonical",
                    settings.followTeleportDistance == 14.0
                            && settings.followRight == 1.65
                            && settings.followForward == 1.65
                            && settings.followHover == 1.05
                            && settings.followSwimHover == 0.9
                            && settings.followBobAmplitude == 0.05
                            && settings.followBobPeriodTicks == 60L
                            && settings.followMaxSpeed == 0.42
                            && settings.followFlyerSpeed == 0.50
                            && settings.followTurnSpeed == 10.0
                            && settings.followSettleRadius == 0.35
                            && settings.followAccel == 0.08
                            && settings.followAnchorTurnSpeed == 6.0
                            && settings.followYFilter == 0.04
                            && settings.followSitAfterSeconds == 20L);
            check("corner pink default",
                    settings.fillerCorner
                            == org.bukkit.Material.PINK_STAINED_GLASS_PANE);
        } catch (Throwable e) {
            check("catalogValidation threw: " + e, false);
        }
    }

    private static java.util.Map<String, Object> petRow(
            String id, String entity, Object price) {
        java.util.Map<String, Object> raw =
                new java.util.HashMap<String, Object>();
        raw.put("id", id);
        raw.put("name", id);
        raw.put("entity", entity);
        if (price != null) raw.put("price", price);
        raw.put("icon", "BONE");
        return raw;
    }

    private static void petMath() {
        // Death cooldown: manual recall blocked until readyAt.
        eq("pet cooldown remaining", 30000,
                PetMath.cooldownRemainingMs(61000, 31000));
        eq("pet cooldown ready exact", 0,
                PetMath.cooldownRemainingMs(61000, 61000));
        eq("pet cooldown seconds ceil", 31,
                PetMath.cooldownRemainingSeconds(61500, 31000));
        eq("pet cooldown seconds exact", 30,
                PetMath.cooldownRemainingSeconds(61000, 31000));
        eq("pet cooldown seconds ready", 0,
                PetMath.cooldownRemainingSeconds(61000, 61500));
        // Recall is not a heal: stored health restored exactly.
        check("pet health restored exact",
                PetMath.restoredHealth(3.5, 20) == 3.5);
        check("pet health new pet full",
                PetMath.restoredHealth(0, 20) == 20);
        check("pet health clamped to max",
                PetMath.restoredHealth(30, 20) == 20);
        check("pet health NaN stored full",
                PetMath.restoredHealth(Double.NaN, 20) == 20);
        // Interaction guards (Paper = mod, shared PetMath):
        // bucket/leash/name-tag/feed/ride/sit always cancelled
        // for a pet, owner included; non-pets untouched.
        check("pet interact cancelled",
                PetMath.interactCancelled(true));
        check("non-pet interact allowed",
                !PetMath.interactCancelled(false));
        check("pet leash cancelled", PetMath.leashCancelled(true));
        check("non-pet leash allowed", !PetMath.leashCancelled(false));
        // Damage TO pet truth table (invulnerable, friendlyFire,
        // playerCaused): default true/false cancels everything.
        check("dmg to pet invuln player",
                PetMath.damageToPetCancelled(true, false, true));
        check("dmg to pet invuln mob/env",
                PetMath.damageToPetCancelled(true, false, false));
        check("dmg to pet invuln beats friendly-fire",
                PetMath.damageToPetCancelled(true, true, true));
        check("dmg to pet player blocked no-ff",
                PetMath.damageToPetCancelled(false, false, true));
        check("dmg to pet mob lands no-invuln",
                !PetMath.damageToPetCancelled(false, false, false));
        check("dmg to pet player lands ff",
                !PetMath.damageToPetCancelled(false, true, true));
        check("dmg to pet mob lands ff",
                !PetMath.damageToPetCancelled(false, true, false));
        // Damage BY pet always cancelled (melee or its projectile).
        check("dmg by pet melee",
                PetMath.damageByPetCancelled(true, false));
        check("dmg by pet projectile",
                PetMath.damageByPetCancelled(false, true));
        check("dmg by non-pet allowed",
                !PetMath.damageByPetCancelled(false, false));
    }

    /** Natural velocity-follow simulation (pure-math mirror of
     *  the Paper tick): anchor, controller, jump, walk/sprint,
     *  turns, separation, sit, per-kind height. */
    private static void petMotion() {
        // All six default kinds.
        check("kind wolf ground", PetMath.kindOf("WOLF")
                == PetMath.KIND_GROUND);
        check("kind cat ground", PetMath.kindOf("CAT")
                == PetMath.KIND_GROUND);
        check("kind fox ground", PetMath.kindOf("FOX")
                == PetMath.KIND_GROUND);
        check("kind parrot flyer", PetMath.kindOf("PARROT")
                == PetMath.KIND_FLYER);
        check("kind allay flyer", PetMath.kindOf("ALLAY")
                == PetMath.KIND_FLYER);
        check("kind axolotl swimmer", PetMath.kindOf("AXOLOTL")
                == PetMath.KIND_SWIMMER);
        // Heights: flyer hover 1.05, axolotl land 0.9 / water
        // +0.1, ground land 0 (own ground), ground water -0.2,
        // ground airborne 0 (runs below, never lifted).
        check("hover flyer", PetMath.hoverHeight(
                PetMath.KIND_FLYER, false, false, 1.05, 0.9) == 1.05);
        check("hover axolotl land", PetMath.hoverHeight(
                PetMath.KIND_SWIMMER, false, false, 1.05, 0.9) == 0.9);
        check("hover axolotl water", PetMath.hoverHeight(
                PetMath.KIND_SWIMMER, true, false, 1.05, 0.9) == 0.1);
        check("hover ground land zero", PetMath.hoverHeight(
                PetMath.KIND_GROUND, false, false, 1.05, 0.9) == 0.0);
        check("hover ground water", PetMath.hoverHeight(
                PetMath.KIND_GROUND, true, false, 1.05, 0.9) == -0.2);
        check("hover ground airborne zero", PetMath.hoverHeight(
                PetMath.KIND_GROUND, false, true, 1.05, 0.9) == 0.0);
        // Anchor: right 1.65 + forward 1.65 = 2.33 blocks,
        // bearing 45 deg right of centre, peripheral inside
        // the 51 deg half-FOV at FOV 70, never behind.
        check("anchor distance", Math.abs(
                PetMath.anchorDistance(1.65, 1.65) - 2.3335) < 0.001);
        check("anchor bearing", Math.abs(
                PetMath.anchorBearingDegrees(1.65, 1.65) - 45.0) < 0.1);
        check("anchor visible cone",
                PetMath.anchorVisible(1.65, 1.65, 51.0));
        check("old back anchor invisible",
                !PetMath.anchorVisible(1.1, -1.0, 51.0));
        for (double yaw : new double[] {0, 45, 90, 180, 270, -33}) {
            double[] off = PetMath.anchorOffset(yaw, 1.65, 1.65);
            double mag = Math.sqrt(off[0] * off[0] + off[1] * off[1]);
            check("anchor magnitude yaw " + yaw,
                    Math.abs(mag - PetMath.anchorDistance(1.65, 1.65))
                            < 1e-9);
            double yr = Math.toRadians(yaw);
            double fwd = off[0] * -Math.sin(yr) + off[1] * Math.cos(yr);
            double rgt = off[0] * -Math.cos(yr) + off[1] * -Math.sin(yr);
            check("anchor forward yaw " + yaw,
                    Math.abs(fwd - 1.65) < 1e-9
                            && Math.abs(rgt - 1.65) < 1e-9);
        }
        // Controller units.
        double[] settled = PetMath.desiredVelocity(
                0, 64, 0, 0.2, 64, 0, 0.18, 0.42, 0.35);
        check("desired zero inside settle",
                settled[0] == 0.0 && settled[1] == 0.0
                        && settled[2] == 0.0);
        double[] prop = PetMath.desiredVelocity(
                0, 64, 0, 1.0, 64, 0, 0.18, 0.42, 0.35);
        check("desired proportional", Math.abs(prop[0] - 0.18) < 1e-9);
        double[] capped = PetMath.desiredVelocity(
                0, 64, 0, 100.0, 64, 0, 0.18, 0.42, 0.35);
        check("desired capped", Math.abs(capped[0] - 0.42) < 1e-9);
        double[] accel = PetMath.clampAccel(
                0, 0, 0, 0.42, 0, 0, 0.08);
        check("accel clamped", Math.abs(accel[0] - 0.08) < 1e-9);
        double[] accelDiag = PetMath.clampAccel(
                0.1, 0, 0, -0.42, 0.3, 0, 0.08);
        check("accel diagonal magnitude",
                Math.abs(Math.hypot(accelDiag[0] - 0.1, accelDiag[1])
                        - 0.08) < 1e-9);
        check("filterY alpha", Math.abs(
                PetMath.filterY(64, 65, 0.04, 0.03) - 64.03) < 1e-9);
        check("filterY small gap", Math.abs(
                PetMath.filterY(64, 64.5, 0.04, 0.03) - 64.02) < 1e-9);
        check("anchor yaw step capped",
                PetMath.anchorYawStep(0, 90, 6.0) == 6.0);
        check("anchor yaw step wrap",
                PetMath.anchorYawStep(170, -170, 6.0) == 176.0);
        double[] sep = PetMath.separationTarget(0, 0, 0.8, 0, 1.6);
        check("separation pushes out",
                Math.abs(Math.hypot(sep[0], sep[1]) - 1.6) < 1e-9
                        && sep[0] > 0);
        double[] sepFar = PetMath.separationTarget(0, 0, 2.0, 0, 1.6);
        check("separation leaves far target",
                sepFar[0] == 2.0 && sepFar[1] == 0.0);
        double[] sepCentre = PetMath.separationTarget(1, 1, 1, 1, 1.6);
        check("separation centre pushed",
                Math.abs(Math.hypot(sepCentre[0] - 1,
                        sepCentre[1] - 1) - 1.6) < 1e-9);
        // Sit decision: 20s still + slow + settled; 0 = never.
        check("sit after still", PetMath.shouldSit(400, 400, 0.0, 0.1));
        check("sit not yet", !PetMath.shouldSit(399, 400, 0.0, 0.1));
        check("sit off at zero", !PetMath.shouldSit(10000, 0, 0.0, 0.1));
        check("sit not while moving",
                !PetMath.shouldSit(400, 400, 0.2, 0.1));
        check("sit not far from anchor",
                !PetMath.shouldSit(400, 400, 0.0, 1.0));
        // Auto-resummon decision gates.
        check("resummon missing active",
                PetMath.shouldResummon(true, false, true, 0));
        check("resummon not when live",
                !PetMath.shouldResummon(true, true, true, 0));
        check("resummon not when dismissed",
                !PetMath.shouldResummon(false, false, true, 0));
        check("resummon not feature off",
                !PetMath.shouldResummon(true, false, false, 0));
        check("resummon not on cooldown",
                !PetMath.shouldResummon(true, false, true, 30));
        check("teleport only truly far",
                !PetMath.teleportNeeded(14.0, 14.0)
                        && PetMath.teleportNeeded(14.1, 14.0));
        check("yaw south", Math.abs(PetMath.yawTowards(0, 1)) < 1e-9);
        check("yaw west", Math.abs(PetMath.yawTowards(-1, 0) - 90)
                < 1e-9);
        check("turn capped 10", PetMath.turnYaw(0, 170, 10) == 10);
        check("turn wrap", PetMath.turnYaw(170, -170, 24) == -170);
        check("bob ground zero", PetMath.bobOffset(10,
                PetMath.KIND_GROUND, 0.05, 60) == 0.0);
        check("bob flyer bounded", Math.abs(PetMath.bobOffset(10,
                PetMath.KIND_FLYER, 0.05, 60)) <= 0.05);
        jumpSim();
        // Walk 4.3 m/s and sprint 5.6 m/s: after settle the
        // pet-owner distance stays in 1.8-3.2, bearing in cone.
        double[] walk = groundSim(4.3 / 20.0, -1, 200);
        check("walk dist band " + walk[4] + "-" + walk[5],
                walk[4] >= 1.8 && walk[5] <= 3.2);
        check("walk bearing in cone " + walk[6], walk[6] <= 51.0);
        double[] sprint = groundSim(5.6 / 20.0, -1, 200);
        check("sprint dist band " + sprint[4] + "-" + sprint[5],
                sprint[4] >= 1.8 && sprint[5] <= 3.2);
        check("sprint bearing in cone " + sprint[6],
                sprint[6] <= 51.0);
        // Turns: inside the cone after <=40 ticks and stays,
        // yaw change <=10/tick, accel <=0.08/tick.
        for (double turn : new double[] {90, 180}) {
            double[] r = groundSim(0.0, turn, 120);
            check("turn " + turn + " in cone by 40, last out "
                    + r[0], r[0] <= 40);
            check("turn " + turn + " final bearing " + r[6],
                    r[6] <= 51.0);
            check("turn " + turn + " max yaw change " + r[2],
                    r[2] <= 10.0 + 1e-9);
            check("turn " + turn + " max accel " + r[3],
                    r[3] <= 0.08 + 1e-9);
        }
        check("walk max accel " + walk[3], walk[3] <= 0.08 + 1e-9);
        check("sprint max yaw change " + sprint[2],
                sprint[2] <= 10.0 + 1e-9);
        // Convergence from 10 blocks behind the anchor.
        {
            double[] off = PetMath.anchorOffset(0, 1.65, 1.65);
            double px = off[0], pz = off[1] - 10.0;
            double vx = 0, vz = 0;
            for (int tick = 0; tick < 100; tick++) {
                double[] desired = PetMath.desiredVelocity(
                        px, 0, pz, off[0], 0, off[1],
                        0.18, 0.42, 0.08);
                double[] next = PetMath.clampAccel(
                        vx, 0, vz, desired[0], 0, desired[2], 0.08);
                vx = next[0]; vz = next[2];
                px += vx; pz += vz;
            }
            check("converges from 10 blocks",
                    Math.hypot(off[0] - px, off[1] - pz) < 0.35);
        }
    }

    /**
     * Owner jump arc (vy 0.42, gravity 0.08, drag 0.98):
     * ground pet Y target is unchanged (hover 0, own ground)
     * and the flyer filtered Y, held through the airborne
     * arc as in the tick, moves <0.15 total.
     */
    private static void jumpSim() {
        double ownerY = 64.0, vy = 0.42, filtered = 64.0;
        double maxFilteredMove = 0.0;
        long airborne = 0;
        for (int tick = 0; tick < 40; tick++) {
            ownerY += vy;
            vy = (vy - 0.08) * 0.98;
            boolean grounded = ownerY <= 64.0;
            if (grounded) { ownerY = 64.0; vy = 0.0; airborne = 0; }
            else airborne++;
            double diff = ownerY - filtered;
            boolean jumpHold = airborne > 0 && airborne <= 15
                    && Math.abs(diff) <= 1.6;
            if (!jumpHold) {
                filtered = PetMath.filterY(filtered, ownerY,
                        0.04, 0.03);
            }
            maxFilteredMove = Math.max(maxFilteredMove,
                    Math.abs(filtered - 64.0));
            check("ground target Y unchanged tick " + tick,
                    PetMath.hoverHeight(PetMath.KIND_GROUND,
                            false, !grounded, 1.05, 0.9) == 0.0);
        }
        check("flyer filtered Y jump move " + maxFilteredMove,
                maxFilteredMove < 0.15);
    }

    /**
     * Ground controller mirror: owner moves +Z at speed
     * blocks/tick (yaw 0) or instantly turns to turnTo at
     * tick 1 (speed 0). Anchor yaw steps 6/tick, target is
     * separation-pushed, desired = proportional correction
     * (gain 0.18, cap 0.42, settle 0.35 moving / 0.08 owner
     * still) + capped anchor-velocity feed-forward, then
     * accel-clamped 0.08 from commanded velocity; pet moves
     * by commanded velocity; yaw turns <=10 toward velocity
     * or owner. Returns {lastTickOutOfCone, finalDist,
     * maxYawChange, maxAccel, minDistAfter40, maxDistAfter40,
     * maxBearingAfter40}.
     */
    private static double[] groundSim(double speed, double turnTo,
                                      int ticks) {
        double ox = 0, oz = 0, ownerYaw = 0, anchorYaw = 0;
        double[] off = PetMath.anchorOffset(0, 1.65, 1.65);
        double px = off[0], pz = off[1];
        double prevAx = px, prevAz = pz;
        double vx = 0, vz = 0;
        double petYaw = PetMath.yawTowards(-px, -pz);
        double lastOut = 0, maxYawChange = 0, maxAccel = 0;
        double minDist = 999, maxDist = 0, maxBearing = 0;
        for (int tick = 1; tick <= ticks; tick++) {
            if (turnTo >= 0 && tick == 1) ownerYaw = turnTo;
            oz += speed;
            anchorYaw = PetMath.anchorYawStep(anchorYaw, ownerYaw,
                    6.0);
            double[] o = PetMath.anchorOffset(anchorYaw, 1.65, 1.65);
            double[] target = PetMath.separationTarget(
                    ox, oz, ox + o[0], oz + o[1], 1.6);
            double avx = target[0] - prevAx;
            double avz = target[1] - prevAz;
            prevAx = target[0]; prevAz = target[1];
            double avMag = Math.hypot(avx, avz);
            if (avMag > 0.42) { avx *= 0.42 / avMag; avz *= 0.42 / avMag; }
            double settle = speed < 0.01 ? 0.08 : 0.35;
            double[] desired = PetMath.desiredVelocity(
                    px, 0, pz, target[0], 0, target[1],
                    0.18, 0.42, settle);
            desired[0] += avx; desired[2] += avz;
            double dMag = Math.hypot(desired[0], desired[2]);
            if (dMag > 0.42) {
                desired[0] *= 0.42 / dMag;
                desired[2] *= 0.42 / dMag;
            }
            double[] next = PetMath.clampAccel(
                    vx, 0, vz, desired[0], 0, desired[2], 0.08);
            maxAccel = Math.max(maxAccel,
                    Math.hypot(next[0] - vx, next[2] - vz));
            vx = next[0]; vz = next[2];
            px += vx; pz += vz;
            double speedH = Math.hypot(vx, vz);
            double targetYaw = speedH > 0.03
                    ? PetMath.yawTowards(vx, vz)
                    : PetMath.yawTowards(ox - px, oz - pz);
            double newYaw = PetMath.turnYaw(petYaw, targetYaw, 10.0);
            maxYawChange = Math.max(maxYawChange,
                    Math.abs(PetMath.wrapDegrees(newYaw - petYaw)));
            petYaw = newYaw;
            double dx = px - ox, dz = pz - oz;
            double dist = Math.hypot(dx, dz);
            double yr = Math.toRadians(ownerYaw);
            double fwd = dx * -Math.sin(yr) + dz * Math.cos(yr);
            double rgt = dx * -Math.cos(yr) + dz * -Math.sin(yr);
            double bearing = Math.abs(Math.toDegrees(
                    Math.atan2(rgt, fwd)));
            if (bearing > 51.0) lastOut = tick;
            if (tick >= 40) {
                minDist = Math.min(minDist, dist);
                maxDist = Math.max(maxDist, dist);
                maxBearing = Math.max(maxBearing, bearing);
            }
        }
        return new double[] { lastOut, Math.hypot(px - ox, pz - oz),
                maxYawChange, maxAccel, minDist, maxDist,
                maxBearing };
    }

    private static void validate() {
        check("price valid", PetValidate.validPrice(3000));
        check("price negative invalid", !PetValidate.validPrice(-1));
        check("world blocked", PetValidate.worldBlocked(
                java.util.Arrays.asList("Lobby"), "lobby"));
        check("world allowed", !PetValidate.worldBlocked(
                java.util.Arrays.asList("lobby"), "world"));
        check("text color", PetText.color("&dPet").indexOf('§') == 0);
        check("text strip", "Pet".equals(PetText.strip(PetText.color("&dPet"))));
    }

    private static void storeMigration() {
        try {
            File dir = new File(System.getProperty("java.io.tmpdir"),
                    "lotus-pets-test-" + System.nanoTime());
            dir.mkdirs();
            File shopDb = new File(dir, "shop.db");
            Class.forName("org.sqlite.JDBC");
            java.sql.Connection c = java.sql.DriverManager.getConnection(
                    "jdbc:sqlite:" + shopDb.getAbsolutePath());
            java.sql.Statement st = c.createStatement();
            st.execute("CREATE TABLE player_state(uuid TEXT PRIMARY KEY,"
                    + "pets TEXT,active_pet TEXT,backpack_slots INTEGER,"
                    + "boss_last INTEGER,crate_pending TEXT)");
            UUID u = UUID.randomUUID();
            st.execute("INSERT INTO player_state VALUES('" + u
                    + "','wolf,cat','cat',9,0,'')");
            st.execute("INSERT INTO player_state VALUES('"
                    + UUID.randomUUID() + "','','',9,0,'')");
            st.close(); c.close();

            PetStore store = new PetStore(new File(dir, "pets.db"), null);
            eq("migrate rows", 1, store.migrateFromShopDb(shopDb));
            PetStore.State state = store.state(u);
            check("migrate owned kept",
                    state.pets.contains("wolf") && state.pets.contains("cat")
                            && state.pets.size() == 2);
            check("migrate active kept", "cat".equals(state.activePet));
            // Buy a third pet, then re-import: must not overwrite.
            state.pets.add("fox");
            state.activePet = "fox";
            state.noiseOn = 0;
            state.particlesOn = 0;
            check("pet save queued async", store.saveState(u));
            eq("migrate idempotent", 0, store.migrateFromShopDb(shopDb));
            check("migrate no overwrite",
                    store.state(u).pets.size() == 3
                            && "fox".equals(store.state(u).activePet));
            check("writer queue bounded",
                    store.writerCapacity() == 1024
                            && store.pendingWrites() <= 1024);
            check("canSaveState while open", store.canSaveState(u));
            store.close();
            // Reopen: queued writes drained on close, data persists.
            PetStore reopened = new PetStore(new File(dir, "pets.db"), null);
            check("pets.db persists",
                    reopened.state(u).pets.size() == 3
                            && "fox".equals(reopened.state(u).activePet));
            eq("noise toggle persists", 0, reopened.state(u).noiseOn);
            eq("particles toggle persists", 0,
                    reopened.state(u).particlesOn);
            reopened.close();
        } catch (Exception e) {
            check("storeMigration threw: " + e, false);
        }
    }
}
