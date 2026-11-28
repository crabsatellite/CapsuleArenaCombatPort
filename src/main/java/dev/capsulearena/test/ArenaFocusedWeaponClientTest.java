package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackFSM;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SpecialAttackFamily;
import dev.capsulearena.combat.WeaponDeliveryKind;
import dev.capsulearena.entity.ArenaProjectileEntity;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Focused real input diagnostics for the nine previously silent key-2 cases. */
public final class ArenaFocusedWeaponClientTest {
    public static final String SCENARIO = "runtime_input_focused_weapon_edges";
    private static final int STAGE_TIMEOUT_TICKS = 180;
    private static final int SPECIAL_OBSERVATION_TICKS = 320;
    private static final int ACTOR_OBSERVATION_TICKS = 240;
    private static final List<String> UNITS = List.of("10127", "10200", "11079", "11087",
            "14027", "14033", "23024", "24020", "24719");
    private record Case(String unit, int slot, int sourceWeaponId, Vec3 receiverCenter, Vec3 receiverOffset, String expectedRefusal,
                        double targetDistance, SpecialAttackFamily special, WeaponDeliveryKind delivery) {
        boolean melee() { return delivery == WeaponDeliveryKind.MELEE; }
        boolean actor() { return delivery == WeaponDeliveryKind.FUNNEL || delivery == WeaponDeliveryKind.REMOTE_MELEE; }
        boolean separateReceiver() { return receiverCenter != null || receiverOffset != null; }
        int observationTicks() {
            if (special.isSpecial()) return SPECIAL_OBSERVATION_TICKS;
            return actor() ? ACTOR_OBSERVATION_TICKS : 100;
        }
        String fixture(boolean scoped) {
            return switch (special) {
                case SPECIAL_MELEE, SPECIAL_MAP_WEAPON -> special.getId();
                case SPECIAL_RANGED -> targetDistance > 0 ? "special_ranged_flight" : special.getId();
                case SPECIAL_RUSH -> "default_rush";
                default -> scoped ? "deployed_weapon_hit" : "named_missile_hit";
            };
        }
    }
    private static List<Case> plan;
    private static boolean scoped;
    private static boolean timedOut;
    private static String planFailure;
    private static String planSha256;
    private static int index, stage, ticks, generation, targetId, aimTargetId, failures, stableAim;
    private static int actionBefore, ammoBefore, minimumAmmo, draws;
    private static int actorFrames;
    private static boolean unlimitedMelee;
    private static int specialSpSequenceBefore;
    private static float targetHealthBefore, minimumTargetHealth;
    private static boolean expectedSpecialObserved;
    private static boolean done;
    private static SourceMouseProfile mouse;
    private static JsonArray trace, cases;
    private static Path output;
    private static CompletableFuture<JsonObject> pending;
    private static CompletableFuture<Integer> receiver;
    private static List<JsonObject> artifacts = List.of();
    private static dev.capsulearena.combat.SourceCombatEventObservation.Subscription ammoObserver;
    private static java.util.concurrent.atomic.AtomicInteger observedAmmoSpent = new java.util.concurrent.atomic.AtomicInteger();

    private ArenaFocusedWeaponClientTest() {}
    public static List<JsonObject> artifacts() { return artifacts; }
    public static void resetForBatch() {
        closeAmmoObserver();
        index = stage = ticks = generation = failures = stableAim = draws = 0;
        targetId = aimTargetId = -1; done = false; pending = null; receiver = null; trace = new JsonArray(); cases = new JsonArray();
        artifacts = List.of(); output = root().resolve(("run/"+ContentIdentity.researchPrefix()+"tests/focused-weapons-") + UUID.randomUUID());
        String file = System.getenv("CAPSULE_FOCUSED_WEAPON_PLAN");
        scoped = file != null && !file.isBlank();
        timedOut = false;
        planFailure = null;
        planSha256 = null;
        plan = UNITS.stream().map(unit -> new Case(unit, 1, 0, null, null, "", 0,
                SpecialAttackFamily.NONE, WeaponDeliveryKind.UNRESOLVED)).toList();
        if (scoped) {
            try {
                byte[] input = Files.readAllBytes(Path.of(file));
                planSha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));
                plan = readPlan(new String(input, StandardCharsets.UTF_8));
            }
            catch (Exception failure) { planFailure = failure.toString(); }
        }
        mouse = SourceMouseProfile.load(); ArenaMouseInputController.beginDeterministicTest(mouse);
    }

    private static List<Case> readPlan(String json) {
        var entries = JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("cases");
        var seen = new java.util.HashSet<String>();
        var result = new java.util.ArrayList<Case>();
        for (var element : entries) {
            var entry = element.getAsJsonObject();
            String unit = entry.get("unit").getAsString();
            int slot = entry.get("slot").getAsInt();
            int weaponId = entry.get("sourceWeaponId").getAsInt();
            var definition = dev.capsulearena.data.UnitRegistry.getUnit(unit);
            var weapon = definition == null || slot < 0 || slot > 3 ? null : definition.getCombatWeapon(slot);
            if (weapon == null || weapon.getSourceWeaponId() != weaponId || !seen.add(unit + ":" + slot)) {
                throw new IllegalArgumentException("Weapon plan differs from installed content: " + unit + ":" + slot);
            }
            Vec3 center = readPoint(entry, "receiverCenter");
            Vec3 offset = readPoint(entry, "receiverOffset");
            if (center != null && offset != null) throw new IllegalArgumentException("Choose one receiver coordinate system");
            String refusal = entry.has("expectedRefusal") ? entry.get("expectedRefusal").getAsString() : "";
            double distance = 0;
            if (entry.has("targetDistance")) {
                distance = entry.get("targetDistance").getAsDouble();
                if (!(distance > 0 && distance <= 30) || center != null) {
                    throw new IllegalArgumentException("Target distance must be within 30 blocks and use the camera target");
                }
            }
            var special = weapon.getSpecialAttackFamily();
            if (special == SpecialAttackFamily.UNRESOLVED || (special.isSpecial() && !refusal.isEmpty())) {
                throw new IllegalArgumentException("Invalid weapon family or refusal for case: " + unit + ":" + slot);
            }
            result.add(new Case(unit, slot, weaponId, center, offset, refusal, distance, special, weapon.getDeliveryKind()));
        }
        if (result.isEmpty()) throw new IllegalArgumentException("Empty weapon plan");
        return List.copyOf(result);
    }

    private static Vec3 readPoint(JsonObject entry, String field) {
        if (!entry.has(field)) return null;
        var point = entry.getAsJsonArray(field);
        if (point.size() != 3) throw new IllegalArgumentException("Receiver coordinates require three values");
        var vector = new Vec3(point.get(0).getAsDouble(), point.get(1).getAsDouble(), point.get(2).getAsDouble());
        if (!Double.isFinite(vector.lengthSqr())) throw new IllegalArgumentException("Receiver coordinates must be finite");
        return vector;
    }
    public static Integer tick() {
        if (done) return failures;
        var mc = Minecraft.getInstance();
        try {
            if (planFailure != null) {
                failures++;
                CapsuleArena.LOGGER.error("[Arena focused weapon] {}", planFailure);
                return finish();
            }
            if (index >= plan.size()) return finish();
            Case selected = plan.get(index);
            int slot = selected.slot();
            boolean special = selected.special().isSpecial();
            int stageTimeout = stage == 3 ? Math.max(STAGE_TIMEOUT_TICKS, selected.observationTicks()) : STAGE_TIMEOUT_TICKS;
            if (++ticks > stageTimeout) throw new IllegalStateException("focused timeout unit=" + selected.unit() + " stage=" + stage);
            if (stage == 0) {
                closeAmmoObserver();
                receiver = null;
                ArenaRuntimeTests.releasePrimaryAttack(); net.minecraft.client.KeyMapping.releaseAll();
                if (scoped) trace = new JsonArray();
                var request = new BareMetalCombatFixturePayload(selected.unit(), selected.fixture(scoped));
                generation = request.generation(); PacketDistributor.sendToServer(request);
                next(1); return null;
            }
            var owner = current();
            if (owner == null || owner.getTestFixtureGeneration() != generation || !owner.hasAppliedUnitDefinition()) return null;
            var targets = mc.level.getEntitiesOfClass(UnitEntity.class, owner.getBoundingBox().inflate(60), g -> g != owner && g.isAlive());
            if (stage == 1) {
                if (targets.size() != 1 || (!special && targets.getFirst().getHealth() != 480)) return null;
                aimTargetId = targetId = targets.getFirst().getId(); stableAim = draws = actorFrames = 0; trace = new JsonArray();
                if (selected.targetDistance() > 0) receiver = moveAimTarget(owner, targetId, selected.targetDistance());
                if (selected.separateReceiver()) {
                    Vec3 point = selected.receiverOffset() == null ? selected.receiverCenter() : owner.position().add(selected.receiverOffset());
                    var placed = placeReceiver(owner, point);
                    receiver = receiver == null ? placed : receiver.thenCombine(placed, (anchor, fixture) -> fixture);
                }
                ArenaKeyboardFixture.tapSlot(slot); next(2); return null;
            }
            if (receiver != null) {
                if (!receiver.isDone()) return null;
                targetId = receiver.join();
                receiver = null;
            }
            var target = mc.level.getEntity(targetId) instanceof UnitEntity g ? g : null;
            var sample = poll(slot); if (sample != null) trace.add(sample);
            if (stage == 2) {
                if (owner.getWeaponSlot() != slot || owner.getSyncedAttackFsmState() != AttackState.IDLE || ticks < 15) return null;
                if (!special && selected.separateReceiver() && (target == null || target.getHealth() != 480)) return null;
                if (target == null) throw new IllegalStateException("fresh normal-HP target missing");
                if (special && owner.getSourceSp() != 30_000) return null;
                if (!(mc.level.getEntity(aimTargetId) instanceof UnitEntity aimTarget))
                    throw new IllegalStateException("Camera aim anchor is missing");
                if (selected.targetDistance() > 0 && Math.abs(aimTarget.position().subtract(owner.position())
                        .horizontalDistance() - selected.targetDistance()) > 0.35) return null;
                var camera = mc.gameRenderer.getMainCamera(); Vec3 delta = aimTarget.getSourceCombatOrigin().subtract(camera.getPosition());
                float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
                float pitch = (float) -Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance()));
                float ye = Mth.wrapDegrees(yaw - camera.getYRot()), pe = pitch - camera.getXRot();
                double denominator = owner.getSourceCameraInputScale() * (mouse.mouseSettingRaw208() * 30 + 150);
                int dx = (int) Math.round(Math.toRadians(ye) * denominator * .75);
                int dy = (int) Math.round(Math.toRadians(pe) * denominator * .75);
                ((SourceMouseTestAccess) (Object) mc.mouseHandler).capsulearena$injectMouseMotion(dx, mouse.invertMouseY() ? -dy : dy, 1.0 / 60);
                stableAim = Math.abs(ye) < .5 && Math.abs(pe) < .5 ? stableAim + 1 : 0;
                if (stableAim < 3) return null;
                actionBefore = owner.getCombatActionSequence(); ammoBefore = minimumAmmo = owner.getSyncedWeaponHudAmmoCurrent(slot);
                unlimitedMelee = selected.melee() && owner.getSyncedWeaponHudAmmoMax(slot) == 0;
                targetHealthBefore = minimumTargetHealth = target.getHealth();
                specialSpSequenceBefore = owner.getSpecialSpConsumeSequence();
                expectedSpecialObserved = false;
                if (scoped && !special) watchAmmo(owner, selected);
                ArenaRuntimeTests.pressPrimaryAttack(2); next(3); return null;
            }
            if (stage == 3) {
                minimumAmmo = Math.min(minimumAmmo, owner.getSyncedWeaponHudAmmoCurrent(slot));
                var draw = UnitMeshRenderer.lastActionDraw(owner);
                AttackState ordinaryAction = selected.melee() ? AttackState.MELEE_ATTACK : AttackState.RANGE_ATTACK;
                if (draw != null && (special ? AttackFSM.isSpecialState(draw.state()) : draw.state() == ordinaryAction)) draws++;
                if (target != null) minimumTargetHealth = Math.min(minimumTargetHealth, target.getHealth());
                boolean ammoUsed = scoped ? minimumAmmo < ammoBefore || observedAmmoSpent.get() > 0 : minimumAmmo == ammoBefore - 1;
                boolean hit = target != null && target.getHealth() < 480 && (scoped || target.getHealth() > 0);
                boolean passed = owner.getCombatActionSequence() > actionBefore && (unlimitedMelee || ammoUsed)
                        && hit && draws > 0;
                if (selected.actor()) {
                    for (var actor : mc.level.getEntitiesOfClass(ArenaProjectileEntity.class, owner.getBoundingBox().inflate(64),
                            projectile -> projectile.getOwner() == owner
                                    && projectile.getDeliveryKind() == selected.delivery()
                                    && projectile.getSourceWeaponId() == selected.sourceWeaponId())) {
                        actorFrames = Math.max(actorFrames, actor.getClientRenderedFrames());
                    }
                    passed = ammoUsed && hit && actorFrames > 0;
                }
                if (special) {
                    expectedSpecialObserved |= owner.getActiveSpecialAttackFamily() == selected.special();
                    passed = expectedSpecialObserved && minimumTargetHealth < targetHealthBefore && draws > 0
                            && owner.getSpecialSpConsumeSequence() == specialSpSequenceBefore + 1
                            && owner.getLastSpecialSpBefore() == 30_000 && owner.getLastSpecialSpAfter() == 20_000
                            && owner.getSyncedAttackFsmState() == AttackState.IDLE;
                }
                if (!selected.expectedRefusal().isEmpty()) {
                    if (ticks < 100) return null;
                    boolean refused = false;
                    boolean unchanged = target != null && target.getHealth() == 480 && !ammoUsed && draws == 0;
                    for (var value : trace) {
                        var server = value.getAsJsonObject();
                        refused |= selected.expectedRefusal().equals(server.get("refusal").getAsString());
                        unchanged &= server.get("action").getAsInt() == actionBefore
                                && server.get("ammo").getAsInt() == ammoBefore
                                && server.get("cooldown").getAsInt() == 0
                                && server.get("state").getAsString().equals(AttackState.IDLE.name());
                    }
                    passed = refused && unchanged;
                }
                if (!passed && ticks < selected.observationTicks()) return null;
                ArenaRuntimeTests.releasePrimaryAttack();
                var row = caseReceipt(selected, passed);
                row.addProperty("actionBefore", actionBefore); row.addProperty("actionAfter", owner.getCombatActionSequence());
                row.addProperty("ammoBefore", ammoBefore); row.addProperty("minimumAmmo", minimumAmmo);
                if (scoped) row.addProperty("serverObservedAmmoSpent", observedAmmoSpent.get());
                if (selected.melee()) row.addProperty("unlimitedMelee", unlimitedMelee);
                if (selected.actor()) row.addProperty("ownedActorDraws", actorFrames);
                row.addProperty("targetHpAfter", target == null ? -1 : target.getHealth()); row.addProperty("ownerActionDraws", draws);
                if (special) {
                    row.addProperty("specialFamily", selected.special().getId());
                    row.addProperty("familyObserved", expectedSpecialObserved);
                    row.addProperty("targetHpBefore", targetHealthBefore);
                    row.addProperty("targetHpMinimum", minimumTargetHealth);
                    row.addProperty("lastSpBefore", owner.getLastSpecialSpBefore());
                    row.addProperty("lastSpAfter", owner.getLastSpecialSpAfter());
                    row.addProperty("spConsumptions", owner.getSpecialSpConsumeSequence() - specialSpSequenceBefore);
                    row.addProperty("finishedIdle", owner.getSyncedAttackFsmState() == AttackState.IDLE);
                }
                row.add("trace", trace); cases.add(row); if (!passed) failures++;
                index++; pending = null; next(0);
            }
            return null;
        } catch (Throwable error) {
            failures++;
            CapsuleArena.LOGGER.error("[Arena focused weapon] diagnostic failed case={}", plan.get(index), error);
            if (!scoped) return finish();
            var row = caseReceipt(plan.get(index), false);
            row.addProperty("failure", error.toString());
            row.add("trace", trace);
            cases.add(row);
            index++; pending = null; next(0);
            return null;
        }
    }

    private static JsonObject caseReceipt(Case selected, boolean passed) {
        var row = new JsonObject();
        row.addProperty("unit", selected.unit());
        row.addProperty("slot", selected.slot());
        if (scoped) row.addProperty("sourceWeaponId", selected.sourceWeaponId());
        if (!selected.expectedRefusal().isEmpty()) row.addProperty("expectedRefusal", selected.expectedRefusal());
        if (selected.targetDistance() > 0) row.addProperty("targetDistance", selected.targetDistance());
        if (selected.receiverCenter() != null) row.add("receiverCenter", new GsonBuilder().create().toJsonTree(selected.receiverCenter()));
        if (selected.receiverOffset() != null) row.add("receiverOffset", new GsonBuilder().create().toJsonTree(selected.receiverOffset()));
        row.addProperty("passed", passed);
        return row;
    }

    private static CompletableFuture<Integer> placeReceiver(UnitEntity owner, Vec3 center) {
        var mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        if (server == null) throw new IllegalStateException("Trajectory fixture requires the integrated test world");
        var playerId = mc.player.getUUID();
        int fixture = owner.getTestFixtureGeneration();
        var result = new CompletableFuture<Integer>();
        server.execute(() -> {
            try {
                var player = server.getPlayerList().getPlayer(playerId);
                if (player == null || !(player.getVehicle() instanceof UnitEntity shooter)
                        || shooter.getTestFixtureGeneration() != fixture || center.distanceToSqr(shooter.position()) > 60 * 60) {
                    throw new IllegalStateException("Trajectory receiver is outside the active fixture");
                }
                var target = dev.capsulearena.ModEntities.UNIT_ENTITY.get().create(player.serverLevel());
                if (target == null) throw new IllegalStateException("Receiver could not be created");
                target.setUnitId("10001");
                target.setNoAi(true);
                target.setNoGravity(true);
                target.setPos(center.x, center.y - target.getBbHeight() / 2.0, center.z);
                target.addTag("arena_bare_metal_fixture");
                if (!player.serverLevel().addFreshEntity(target)) throw new IllegalStateException("Receiver could not be placed");
                result.complete(target.getId());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        return result;
    }

    private static CompletableFuture<Integer> moveAimTarget(UnitEntity owner, int targetId, double distance) {
        var server = Minecraft.getInstance().getSingleplayerServer();
        if (server == null) throw new IllegalStateException("Short-range fixture requires the integrated test world");
        int ownerId = owner.getId();
        int fixture = owner.getTestFixtureGeneration();
        var result = new CompletableFuture<Integer>();
        server.execute(() -> {
            try {
                var level = server.overworld();
                if (!(level.getEntity(ownerId) instanceof UnitEntity shooter) || shooter.getTestFixtureGeneration() != fixture
                        || !(level.getEntity(targetId) instanceof UnitEntity target)
                        || !target.getTags().contains("arena_bare_metal_fixture")) {
                    throw new IllegalStateException("Short-range target is outside the active fixture");
                }
                Vec3 delta = target.position().subtract(shooter.position()).multiply(1, 0, 1).normalize().scale(distance);
                target.teleportTo(shooter.getX() + delta.x, target.getY(), shooter.getZ() + delta.z);
                result.complete(targetId);
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        return result;
    }

    private static void watchAmmo(UnitEntity owner, Case selected) {
        var caseMeter = new java.util.concurrent.atomic.AtomicInteger();
        observedAmmoSpent = caseMeter;
        ammoObserver = dev.capsulearena.combat.SourceCombatEventObservation.observe(event -> {
            if (event.stage().equals("source-weapon-ammo-spent")
                    && selected.slot() == (int) event.values().get("slot")
                    && selected.sourceWeaponId() == (int) event.values().get("weaponId")) {
                caseMeter.addAndGet((int) event.values().get("before") - (int) event.values().get("after"));
            }
        });
        ammoObserver.watch(owner.getUUID());
    }

    private static void closeAmmoObserver() {
        if (ammoObserver != null) { ammoObserver.close(); ammoObserver = null; }
        observedAmmoSpent = new java.util.concurrent.atomic.AtomicInteger();
    }

    private static JsonObject poll(int slot) {
        if (pending == null) {
            var mc = Minecraft.getInstance(); var player = mc.player.getUUID();
            var future = new CompletableFuture<JsonObject>(); pending = future;
            mc.getSingleplayerServer().execute(() -> {
                try {
                    var p = mc.getSingleplayerServer().getPlayerList().getPlayer(player);
                    if (!(p.getVehicle() instanceof UnitEntity g)) throw new IllegalStateException("server pilot missing");
                    var row = new JsonObject(); row.addProperty("serverTick", p.serverLevel().getGameTime());
                    row.addProperty("unit", g.getUnitId()); row.addProperty("selection", g.getWeaponSlot());
                    row.addProperty("state", g.getAttackFSM().getCurrentState().name()); row.addProperty("activeSlot", g.getAttackFSM().getActiveSlot());
                    row.addProperty("action", g.getCombatActionSequence()); row.addProperty("held", g.isOriginalPrimaryAttackInputHeld());
                    row.addProperty("inputSlot", g.getOriginalPrimaryAttackSlot()); row.addProperty("lockTarget", g.getLockedTargetId());
                    row.addProperty("ammo", g.getAttackFSM().getWeaponSlot(slot).getAmmoCurrent());
                    row.addProperty("cooldown", g.getAttackFSM().getCooldownTimer(slot));
                    row.addProperty("refusal", g.getSourceRangedClockAdmissionFailure());
                    if (slot == 3) {
                        row.addProperty("specialPhase", g.getSpecialAttackPhase().name());
                        row.addProperty("specialPrimaryTarget", g.getSpecialPrimaryTargetId());
                        row.addProperty("specialControlledTargets", g.getSpecialControlledTargetCount());
                        row.addProperty("specialAffectedTargets", g.getSpecialAffectedTargetCount());
                    }
                    future.complete(row);
                } catch (Throwable error) { future.completeExceptionally(error); }
            }); return null;
        }
        if (!pending.isDone()) return null;
        var row = pending.join(); pending = null; return row;
    }
    private static Integer finish() {
        done = true; closeAmmoObserver(); ArenaRuntimeTests.releasePrimaryAttack(); ArenaMouseInputController.endDeterministicTest();
        try {
            Files.createDirectories(output); var receipt = new JsonObject(); receipt.addProperty("schemaVersion", 1);
            receipt.addProperty("scenario", SCENARIO); receipt.addProperty("sessionId", System.getenv("MINECRAFT_MOD_TEST_SESSION_ID"));
            receipt.addProperty("passed", failures == 0 && cases.size() == plan.size()); receipt.addProperty("failureCount", failures);
            receipt.addProperty("caseCount", cases.size()); receipt.add("cases", cases);
            if (scoped) {
                receipt.addProperty("plannedCaseCount", plan.size());
                receipt.addProperty("timedOut", timedOut);
                receipt.addProperty("planSha256", planSha256);
                var content = dev.capsulearena.content.ContentPacks.get();
                if (content != null) receipt.addProperty("contentManifestFingerprint", content.manifestFingerprint());
            }
            receipt.addProperty("inputScope", "actual-KeyboardHandler-key2-and-MouseHandler-aim; synthetic-two-tick-KeyMapping-attack; real-C2S-S2C-and-production-renderer");
            receipt.addProperty("fixtureScope", "fresh-normal-HP480-target-per-unit-owned-reset-in-one-client-world; no-FSM-ammo-damage-helper");
            receipt.addProperty("scope", scoped ? "installed-weapon-cases; authoritative-attack-and-drawn-action" : "nine-previous-silent-input-cases-not-all-1111-or-original-game-parity");
            var path = output.resolve("receipt.json"); Files.writeString(path, new GsonBuilder().setPrettyPrinting().create().toJson(receipt) + "\n");
            var artifact = new JsonObject(); artifact.addProperty("path", root().relativize(path).toString().replace('\\', '/'));
            artifact.addProperty("sha256", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)))); artifacts = List.of(artifact);
            CapsuleArena.LOGGER.info("[Arena focused weapon] complete cases={} failures={}", cases.size(), failures);
        } catch (Exception error) { failures++; CapsuleArena.LOGGER.error("focused weapon evidence failed", error); }
        return failures;
    }
    public static int timeoutTicks() {
        return scoped ? Math.max(8_000, 480 + plan.stream().mapToInt(selected -> 3 * STAGE_TIMEOUT_TICKS + 1
                + Math.max(STAGE_TIMEOUT_TICKS, selected.observationTicks())).sum()) : 8_000;
    }

    public static int finishOnTimeout() {
        timedOut = true;
        failures++;
        return finish();
    }
    private static void next(int n) { stage = n; ticks = 0; }
    private static UnitEntity current() { return Minecraft.getInstance().player.getVehicle() instanceof UnitEntity g ? g : null; }
    private static Path root() { return Path.of(System.getProperty(ArenaScenarioTests.PROJECT_ROOT_PROP, ".")).toAbsolutePath().normalize(); }
}
