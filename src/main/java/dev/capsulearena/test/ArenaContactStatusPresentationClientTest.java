package dev.capsulearena.test;

import dev.capsulearena.CapsuleArena;
import dev.capsulearena.ModEntities;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceCombatItemRegistry;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalTestControlPayload;
import dev.capsulearena.vfx.ArenaEffectManager;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Real weapon contacts measure gameplay and victim-owned ZFX independently. */
public final class ArenaContactStatusPresentationClientTest {
    public static final String SCENARIO = "runtime_input_contact_status_presentation";
    private static final Consumer<ServerTickEvent.Post> OBSERVER = event -> observe(event.getServer());
    private static final Set<String> requiredEffects = new HashSet<>();
    private static final Set<Integer> observedEffects = new HashSet<>();
    private static final Set<String> renderedEffects = new HashSet<>();
    private static final Set<String> missingEffects = new java.util.LinkedHashSet<>();
    private static List<Fixture> fixtures;
    private static int index, stage, ticks, generation;
    private static boolean registered, still;
    private static volatile Target target;
    private static volatile Sample sample;

    /** label:attacker:slot:weapon:victim:alternate-victim-or-dash:feature */
    private record Fixture(String label, String attacker, int slot, int weapon,
            String victim, String alternate, int feature) {
        private static Fixture parse(String text) {
            String[] p = text.split(":");
            if (p.length != 7 || !p[0].matches("[a-z0-9-]+"))
                throw new IllegalArgumentException("invalid contact status fixture");
            return new Fixture(p[0], p[1], Integer.parseInt(p[2]), Integer.parseInt(p[3]),
                    p[4], p[5], Integer.parseInt(p[6]));
        }
    }
    private record Target(int id, float health, int ammo, float boost, Fixture fixture) {}
    private record Sample(float healthDelta, int minAmmo, float minBoost) {}

    private ArenaContactStatusPresentationClientTest() {}

    public static void cleanup() {
        if (registered) {
            NeoForge.EVENT_BUS.unregister(OBSERVER);
            ArenaEffectManager.getInstance().setBirthObserver(null);
        }
        registered = false;
        target = null;
        sample = null;
    }

    public static void resetForBatch() {
        cleanup();
        fixtures = null;
        index = stage = ticks = generation = 0;
        missingEffects.clear();
    }

    public static Integer tick() {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (mc.player == null || mc.level == null || server == null || mc.screen != null || mc.getOverlay() != null)
            return null;
        if (++ticks > 150) return fail("timed out in stage " + stage + " sample=" + sample);
        try {
            if (fixtures == null) {
                String requiredResource = System.getProperty("capsulearena.tests.contactStatusRequiredResource", "");
                if (!requiredResource.isBlank()) {
                    var id = net.minecraft.resources.ResourceLocation.parse(requiredResource);
                    var found = mc.getResourceManager().getResource(id);
                    if (found.isEmpty()) return fail("missing additional pack resource " + id);
                    CapsuleArena.LOGGER.info("[Arena contact status resource] {} from {}", id, found.get().sourcePackId());
                }
                fixtures = Arrays.stream(System.getProperty("capsulearena.tests.contactStatusFixtures", "").split(","))
                        .map(Fixture::parse).toList();
                NeoForge.EVENT_BUS.addListener(OBSERVER);
                ArenaEffectManager.getInstance().setBirthObserver(birth -> {
                    Target victim = target;
                    if (victim != null && birth.parent() == victim.id() && requiredEffects.contains(birth.path()))
                        observedEffects.add(birth.id());
                });
                registered = true;
            }
            Fixture fixture = fixtures.get(index);
            UnitEntity owner = mc.player.getVehicle() instanceof UnitEntity unit
                    && unit.getTestFixtureGeneration() == generation ? unit : null;
            switch (stage) {
                case 0 -> {
                    requiredEffects.clear();
                    observedEffects.clear();
                    renderedEffects.clear();
                    still = false;
                    var request = new BareMetalTestControlPayload(fixture.attacker());
                    generation = request.generation();
                    PacketDistributor.sendToServer(request);
                    advance(1);
                }
                case 1 -> {
                    if (owner == null || !owner.hasAppliedUnitDefinition() || !owner.onGround() || ticks < 16) return null;
                    mc.player.setYRot(0);
                    mc.player.yRotO = 0;
                    mc.player.setXRot(0);
                    mc.player.xRotO = 0;
                    owner.setYRot(0);
                    owner.yRotO = 0;
                    ArenaKeyboardFixture.tapSlot(fixture.slot());
                    advance(2);
                }
                case 2 -> {
                    if (owner == null || owner.getWeaponSlot() != fixture.slot()
                            || owner.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 15) return null;
                    var slot = owner.getAttackFSM().getWeaponSlot(fixture.slot());
                    if (slot == null || slot.getSourceWeaponId() != fixture.weapon())
                        return fail("authored weapon differs from the fixture " + fixture);
                    var status = SourceCombatItemRegistry.getStatusProfile(slot.getSourceProfile().specialFeatureId());
                    if (status == null || status.featureRaw() != fixture.feature())
                        return fail("authored contact status differs from fixture " + fixture);
                    var manager = ArenaEffectManager.getInstance();
                    for (String path : List.of(status.appliedEffectPath(), status.impactEffectPath())) {
                        if (path.isBlank()) continue;
                        if (manager.getOrLoadEffectDef(path) == null) return fail("missing pack asset " + path);
                        requiredEffects.add(ArenaEffectManager.effectResourcePathFromObsPath(path));
                    }
                    if (requiredEffects.isEmpty()) return fail("fixture has no authored effects");
                    int id = owner.getId();
                    double distance = Math.min(8.0, slot.range * 0.75);
                    server.execute(() -> placeTarget(server, fixture, id, distance));
                    advance(3);
                }
                case 3 -> {
                    if (target == null || !(mc.level.getEntity(target.id()) instanceof UnitEntity victim)
                            || !victim.hasAppliedUnitDefinition() || ticks < 24) return null;
                    ArenaRuntimeTests.pressPrimaryAttack(3);
                    advance(4);
                }
                case 4 -> {
                    ArenaEvidenceCapture.frame(fixture.label());
                    var manager = ArenaEffectManager.getInstance();
                    for (int id : observedEffects) {
                        var effect = manager.getEffect(id);
                        if (effect != null && effect.activeParticleCount() > 0)
                            renderedEffects.add(effect.def.sourcePath);
                    }
                    if (!still && !renderedEffects.isEmpty()) {
                        ArenaEvidenceCapture.still(fixture.label() + "-victim-effect");
                        still = true;
                    }
                    if (ticks < 50) return null;
                    if (!still) ArenaEvidenceCapture.still(fixture.label() + "-no-victim-effect");
                    Target initial = target;
                    Sample result = sample;
                    CapsuleArena.LOGGER.info("[Arena contact status result] case={} initial={} actual={} required={} born={} rendered={}",
                            fixture.label(), initial, result, requiredEffects, observedEffects.size(), renderedEffects);
                    if (initial == null || result == null || !(result.healthDelta() > 0))
                        return fail("weapon did not hit the configured victim for " + fixture.label());
                    if (fixture.feature() == 3 && (initial.ammo() <= 0 || result.minAmmo() != 0))
                        return fail("ammo fault did not empty both weapon banks");
                    if (fixture.feature() == 5 && (!(initial.boost() > 0) || result.minBoost() != 0))
                        return fail("boost fault did not empty the gauge");
                    if (!renderedEffects.containsAll(requiredEffects)) missingEffects.add(fixture.label());
                    target = null;
                    sample = null;
                    if (++index == fixtures.size()) {
                        if (!missingEffects.isEmpty()) return fail("missing rendered victim effects " + missingEffects);
                        cleanup();
                        return 0;
                    }
                    advance(0);
                }
                default -> throw new IllegalStateException("unknown contact status test stage");
            }
        } catch (RuntimeException error) {
            return fail(error.toString());
        }
        return null;
    }

    private static void placeTarget(MinecraftServer server, Fixture fixture, int ownerId, double distance) {
        var level = server.overworld();
        if (!(level.getEntity(ownerId) instanceof UnitEntity owner)) return;
        UnitEntity victim = ModEntities.UNIT_ENTITY.get().create(level);
        if (victim == null) throw new IllegalStateException("failed to create contact victim");
        victim.setUnitId(fixture.victim());
        victim.addTag(ArenaTestFixtures.TAG);
        victim.setPos(owner.getX(), owner.getY(), owner.getZ() + distance);
        victim.setYRot(180);
        if (!level.addFreshEntity(victim)) throw new IllegalStateException("failed to spawn contact victim");
        victim.getAttribute(Attributes.MAX_HEALTH).setBaseValue(2048);
        victim.setHealth(victim.getMaxHealth());
        target = new Target(victim.getId(), victim.getHealth(), ammo(victim, fixture), victim.getBoostGauge(), fixture);
    }

    private static int ammo(UnitEntity victim, Fixture fixture) {
        var active = victim.getAttackFSM().getWeaponBank();
        var alternate = fixture.alternate().equals("-") ? null : victim.getSourceWeaponBank(fixture.alternate());
        int total = 0;
        for (int slot = 0; slot < 3; slot++) {
            var weapon = active.slot(slot);
            if (weapon != null) total += weapon.getAmmoCurrent();
            if (alternate != null && alternate != active && alternate.slot(slot) != null)
                total += alternate.slot(slot).getAmmoCurrent();
        }
        return total;
    }

    private static void observe(MinecraftServer server) {
        Target initial = target;
        if (initial == null || !(server.overworld().getEntity(initial.id()) instanceof UnitEntity victim)) return;
        Sample previous = sample;
        float damage = initial.health() - victim.getHealth();
        int ammo = ammo(victim, initial.fixture());
        float boost = victim.getBoostGauge();
        if (target == initial) sample = previous == null ? new Sample(damage, ammo, boost)
                : new Sample(Math.max(damage, previous.healthDelta()), Math.min(ammo, previous.minAmmo()),
                        Math.min(boost, previous.minBoost()));
    }

    private static void advance(int next) {
        stage = next;
        ticks = 0;
    }

    private static int fail(String message) {
        CapsuleArena.LOGGER.error("[Arena contact status] {}", message);
        cleanup();
        return 1;
    }
}
