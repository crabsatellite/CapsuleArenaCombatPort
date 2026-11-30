package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModEntities;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.client.hud.ArenaWeaponCursorRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Client before/after scenarios for #215 (multi-target melee cleave, wide lock cone, and ranged target sphere). */
public final class ArenaWave0147ClientScenario {
    public static final String MELEE_CLEAVE_215 = "runtime_input_wave0147_melee_cleave_215";
    public static final String RANGED_LOCK_SPHERE_215 = "runtime_input_wave0147_ranged_lock_sphere_215";

    private static String scenario = "";
    private static int phase;
    private static int ticks;
    private static int generation;
    private static boolean primaryHeld;
    private static boolean useHeld;
    private static CompletableFuture<String> serverFuture;

    private static int actorA = -1;
    private static int actorB = -1;
    private static float initialHpA;
    private static float initialHpB;
    private static boolean afterCaptured;
    private static boolean wideLockAcquired;
    private static boolean cursorAcquired;
    private static int hitSeenTicks;

    private ArenaWave0147ClientScenario() {}

    public static boolean handles(String id) {
        return MELEE_CLEAVE_215.equals(id) || RANGED_LOCK_SPHERE_215.equals(id);
    }

    public static void resetForBatch(String id) {
        cleanup();
        scenario = id;
        phase = 0;
        ticks = 0;
        generation = 0;
        serverFuture = null;
        actorA = -1;
        actorB = -1;
        initialHpA = 0.0f;
        initialHpB = 0.0f;
        afterCaptured = false;
        wideLockAcquired = false;
        cursorAcquired = false;
        hitSeenTicks = 0;
    }

    public static void cleanup() {
        hitSeenTicks = 0;
        if (primaryHeld) {
            ArenaRuntimeTests.releasePrimaryAttack();
            primaryHeld = false;
        }
        if (useHeld) {
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && mc.options != null) {
                mc.options.keyUse.setDown(false);
            }
            useHeld = false;
        }
        dev.capsulearena.client.camera.ArenaMouseInputController.endDeterministicTest();
    }

    public static Integer tick() {
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null || mc.level == null
                || mc.screen != null || mc.getOverlay() != null) {
            return null;
        }
        if (++ticks > 420) {
            return finish("timed out in " + scenario + " phase " + phase);
        }
        UnitEntity unit = mc.player.getVehicle() instanceof UnitEntity carrier
                && carrier.getTestFixtureGeneration() == generation ? carrier : null;
        return switch (scenario) {
            case MELEE_CLEAVE_215 -> tickMeleeCleave215(mc, server, unit);
            case RANGED_LOCK_SPHERE_215 -> tickRangedLockSphere215(mc, server, unit);
            default -> finish("unknown scenario " + scenario);
        };
    }

    private static Integer tickMeleeCleave215(Minecraft mc, MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("10001", "beam_rifle");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                var existing = findTargets(unit);
                if (existing.size() != 1) return null;
                int ownerId = unit.getId();
                int targetAId = existing.getFirst().getId();
                actorA = targetAId;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (!(level.getEntity(ownerId) instanceof UnitEntity owner)
                            || !(level.getEntity(targetAId) instanceof UnitEntity targetA)) {
                        serverFuture.completeExceptionally(new IllegalStateException("melee cleave fixture missing"));
                        return;
                    }
                    configureDurableTarget(targetA, owner.getX() - 1.15, owner.getY(), owner.getZ() + 2.65, 100.0f);
                    UnitEntity targetB = ModEntities.UNIT_ENTITY.get().create(level);
                    if (targetB == null) {
                        serverFuture.completeExceptionally(new IllegalStateException("second cleave target failed"));
                        return;
                    }
                    targetB.setUnitId("10001");
                    targetB.setPos(owner.getX() + 1.15, owner.getY(), owner.getZ() + 2.65);
                    targetB.setYRot(180.0f);
                    targetB.addTag(ArenaTestFixtures.TAG);
                    level.addFreshEntity(targetB);
                    configureDurableTarget(targetB, owner.getX() + 1.15, owner.getY(), owner.getZ() + 2.65, 100.0f);
                    actorB = targetB.getId();
                    serverFuture.complete("ready");
                });
                mc.player.setYRot(0.0f);
                mc.player.setXRot(8.0f);
                unit.setYRot(0.0f);
                ArenaMouseInputController.beginDeterministicTest(SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(0);
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null) return null;
                boolean aimed = steerCameraToPoint(mc, unit, unit.position().add(0.0, 1.35, 2.65));
                unit.setYRot(0.0f);
                if (unit.getWeaponSlot() != 0 || unit.getSyncedAttackFsmState() != AttackState.IDLE
                        || (!aimed && ticks < 24) || ticks < 16) {
                    return null;
                }
                var tA = mc.level.getEntity(actorA) instanceof UnitEntity u ? u : null;
                var tB = mc.level.getEntity(actorB) instanceof UnitEntity u ? u : null;
                if (tA == null || tB == null) return null;
                initialHpA = tA.getHealth();
                initialHpB = tB.getHealth();
                ArenaEvidenceCapture.still("wave0147-215-melee-before");
                ArenaRuntimeTests.pressPrimaryAttack(4);
                primaryHeld = true;
                advance();
            }
            case 3 -> {
                if (unit == null) return null;
                if (ticks >= 4 && primaryHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                var tA = mc.level.getEntity(actorA) instanceof UnitEntity u ? u : null;
                var tB = mc.level.getEntity(actorB) instanceof UnitEntity u ? u : null;
                boolean hitSeen = (tA != null && tA.getHealth() < initialHpA - 0.1f)
                        || (tB != null && tB.getHealth() < initialHpB - 0.1f);
                if (hitSeen) hitSeenTicks++;
                if (!afterCaptured && ((hitSeen && hitSeenTicks >= 11) || ticks >= 25)) {
                    afterCaptured = true;
                    ArenaEvidenceCapture.still("wave0147-215-melee-after");
                }
                if (ticks >= 32) {
                    float hpA = tA != null ? tA.getHealth() : initialHpA;
                    float hpB = tB != null ? tB.getHealth() : initialHpB;
                    int damagedTargets = (hpA < initialHpA - 0.1f ? 1 : 0) + (hpB < initialHpB - 0.1f ? 1 : 0);
                    CapsuleArena.LOGGER.info(
                            "[Arena wave0147] scenario={} damagedTargets={} hpA={}..{} hpB={}..{}",
                            scenario, damagedTargets, initialHpA, hpA, initialHpB, hpB);
                    if (damagedTargets < 2) {
                        return finish("melee cleave hit only damagedTargets=" + damagedTargets
                                + " hpA=" + hpA + " hpB=" + hpB);
                    }
                    return finish(null);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static Integer tickRangedLockSphere215(Minecraft mc, MinecraftServer server, UnitEntity unit) {
        switch (phase) {
            case 0 -> {
                var fixture = new BareMetalCombatFixturePayload("10001", "beam_rifle");
                generation = fixture.generation();
                PacketDistributor.sendToServer(fixture);
                advance();
            }
            case 1 -> {
                if (unit == null || !unit.hasAppliedUnitDefinition() || ticks < 16) return null;
                var existing = findTargets(unit);
                if (existing.size() != 1) return null;
                int ownerId = unit.getId();
                int targetAId = existing.getFirst().getId();
                actorA = targetAId;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (!(level.getEntity(ownerId) instanceof UnitEntity owner)
                            || !(level.getEntity(targetAId) instanceof UnitEntity targetA)) {
                        serverFuture.completeExceptionally(new IllegalStateException("ranged lock fixture missing"));
                        return;
                    }
                    // Off-axis ~56 deg from behind-unit camera (dot ~ 0.56 < 0.78) inside body front hemisphere
                    configureDurableTarget(targetA, owner.getX() + 9.5, owner.getY(), owner.getZ() + 2.5, 100.0f);
                    serverFuture.complete("ready");
                });
                mc.player.setYRot(0.0f);
                mc.player.setXRot(6.0f);
                unit.setYRot(0.0f);
                dev.capsulearena.client.camera.ArenaMouseInputController.beginDeterministicTest(
                        dev.capsulearena.client.camera.SourceMouseProfile.load());
                ArenaKeyboardFixture.tapSlot(1);
                advance();
            }
            case 2 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || unit.getWeaponSlot() != 1
                        || unit.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 10) {
                    return null;
                }
                mc.options.keyUse.setDown(true);
                useHeld = true;
                advance();
            }
            case 3 -> {
                if (unit == null) return null;
                if (unit.getLockedTargetId() == actorA) {
                    wideLockAcquired = true;
                }
                if (ticks < 8) return null;
                mc.options.keyUse.setDown(false);
                useHeld = false;
                int ownerId = unit.getId();
                int targetAId = actorA;
                serverFuture = new CompletableFuture<>();
                server.execute(() -> {
                    var level = server.overworld();
                    if (!(level.getEntity(ownerId) instanceof UnitEntity owner)
                            || !(level.getEntity(targetAId) instanceof UnitEntity targetA)) {
                        serverFuture.completeExceptionally(new IllegalStateException("ranged sphere fixture missing"));
                        return;
                    }
                    targetA.setUnitId("13001");
                    configureDurableTarget(targetA, owner.getX(), owner.getY(), owner.getZ() + 14.0, 100.0f);
                    serverFuture.complete("ready");
                });
                advance();
            }
            case 4 -> {
                if (!serverFuture.isDone()) return null;
                serverFuture.join();
                if (unit == null || unit.getLockedTargetId() >= 0 || ticks < 10) return null;
                var target = mc.level.getEntity(actorA) instanceof UnitEntity u ? u : null;
                if (target == null || !"13001".equals(target.getUnitId())) return null;
                // Steer camera via mouse motion (+1.70 offset: outside MC AABB, inside 13001's 2.70 target sphere)
                Vec3 aimPoint = target.getSourceCombatOrigin().add(2.15, 0.0, 0.0);
                boolean aimed = steerCameraToPoint(mc, unit, aimPoint);
                if ((!aimed || !ArenaWeaponCursorRenderer.lastAcquired() || ticks < 14) && ticks < 38) {
                    return null;
                }
                initialHpA = target.getHealth();
                advance();
            }
            case 5 -> {
                if (unit == null) return null;
                var target = mc.level.getEntity(actorA) instanceof UnitEntity u ? u : null;
                if (target != null) {
                    steerCameraToPoint(mc, unit, target.getSourceCombatOrigin().add(2.15, 0.0, 0.0));
                }
                if (ticks < 4) return null;
                cursorAcquired = ArenaWeaponCursorRenderer.lastAcquired();
                ArenaEvidenceCapture.still("wave0147-215-ranged-before");
                ArenaRuntimeTests.pressPrimaryAttack(4);
                primaryHeld = true;
                advance();
            }
            case 6 -> {
                if (unit == null) return null;
                if (ticks >= 4 && primaryHeld) {
                    ArenaRuntimeTests.releasePrimaryAttack();
                    primaryHeld = false;
                }
                var target = mc.level.getEntity(actorA) instanceof UnitEntity u ? u : null;
                boolean hitSeen = target != null && target.getHealth() < initialHpA - 0.1f;
                if (hitSeen) hitSeenTicks++;
                if (!afterCaptured && ((hitSeen && hitSeenTicks >= 1) || ticks >= 13)) {
                    afterCaptured = true;
                    ArenaEvidenceCapture.still("wave0147-215-ranged-after");
                }
                if (ticks >= 22) {
                    float hpAfter = target != null ? target.getHealth() : initialHpA;
                    CapsuleArena.LOGGER.info(
                            "[Arena wave0147] scenario={} wideLock={} cursorAcquired={} hpBefore={} hpAfter={}",
                            scenario, wideLockAcquired, cursorAcquired, initialHpA, hpAfter);
                    if (!wideLockAcquired || !cursorAcquired || hpAfter >= initialHpA - 0.1f) {
                        return finish("ranged lock/sphere failed wideLock=" + wideLockAcquired
                                + " cursorAcquired=" + cursorAcquired + " hpAfter=" + hpAfter);
                    }
                    return finish(null);
                }
            }
            default -> throw new IllegalStateException("unknown phase " + phase);
        }
        return null;
    }

    private static void configureDurableTarget(UnitEntity unit, double x, double y, double z, float maxHp) {
        unit.setPos(x, y, z);
        unit.setYRot(180.0f);
        unit.yRotO = 180.0f;
        unit.setNoAi(true);
        unit.setNoGravity(true);
        if (unit.getAttackFSM() != null) unit.getAttackFSM().getGuardSystem().restoreCapacity(0);
        var maxHealth = unit.getAttribute(Attributes.MAX_HEALTH);
        if (maxHealth != null) maxHealth.setBaseValue(maxHp);
        unit.setHealth(maxHp);
    }

    private static List<UnitEntity> findTargets(UnitEntity owner) {
        return owner.level().getEntitiesOfClass(UnitEntity.class, owner.getBoundingBox().inflate(80.0),
                v -> v != owner && v.isAlive()).stream()
                .sorted(Comparator.comparingDouble(v -> v.distanceToSqr(owner)))
                .toList();
    }

    private static boolean steerCameraToPoint(Minecraft mc, UnitEntity owner, Vec3 aim) {
        var camera = mc.gameRenderer.getMainCamera();
        Vec3 delta = aim.subtract(camera.getPosition());
        double yaw = Math.toDegrees(Math.atan2(-delta.x, delta.z));
        double pitch = -Math.toDegrees(Math.atan2(delta.y, Math.hypot(delta.x, delta.z)));
        var mouseProfile = SourceMouseProfile.load();
        double denominator = owner.getSourceCameraInputScale()
                * (mouseProfile.mouseSettingRaw208() * 30.0 + 150.0);
        double dYaw = Mth.wrapDegrees(yaw - camera.getYRot());
        double dPitch = pitch - camera.getXRot();
        int dx = (int) Math.round(Math.toRadians(dYaw) * denominator * 0.75);
        int dy = (int) Math.round(Math.toRadians(dPitch) * denominator * 0.75);
        ((SourceMouseTestAccess) (Object) mc.mouseHandler)
                .capsulearena$injectMouseMotion(dx, mouseProfile.invertMouseY() ? -dy : dy, 1.0f / 60.0f);
        owner.setYRot((float) yaw);
        return Math.abs(dYaw) < 0.45 && Math.abs(dPitch) < 0.45;
    }

    private static void advance() {
        phase++;
        ticks = 0;
        hitSeenTicks = 0;
    }

    private static Integer finish(String failure) {
        cleanup();
        if (failure == null) return 0;
        CapsuleArena.LOGGER.error("[Arena wave0147] {}", failure);
        return 1;
    }
}
