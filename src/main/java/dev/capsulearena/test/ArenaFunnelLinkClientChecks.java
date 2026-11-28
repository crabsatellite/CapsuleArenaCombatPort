package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.*;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.ClientSetup;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceWeaponBank;
import dev.capsulearena.network.BareMetalCombatFixturePayload;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Reused-world bank/renderer integration. Ammo is explicitly seeded, keys/R are real input. */
public final class ArenaFunnelLinkClientChecks {
    private static int stage, ticks, failures, ownerId = -1, renderedSlot = -1;
    private static String renderedForm = "";
    private static List<String> rendered = List.of();
    private static CompletableFuture<Void> seed;
    private static boolean finished;
    private static JsonArray frames = new JsonArray();
    private ArenaFunnelLinkClientChecks() {}
    public static boolean observes(UnitEntity owner) {
        return Boolean.getBoolean("capsulearena.tests.enabled") && !finished && stage > 0
                && ArenaBareMetalFunnelTest.SCENARIO.equals(
                System.getProperty(ArenaScenarioTests.SCENARIOS_PROP, ""))
                && Minecraft.getInstance().player != null
                && owner == Minecraft.getInstance().player.getVehicle()
                && (owner.getUnitId().equals("20034") || owner.getUnitId().equals("20035"));
    }
    public static void observe(UnitEntity owner, int slot, List<String> nodes) {
        renderedForm = owner.getUnitId(); renderedSlot = slot; rendered = List.copyOf(nodes);
    }
    public static Integer tick() {
        if (finished) return failures;
        if (++ticks > 450) return fail("stage timeout " + stage);
        var mc = Minecraft.getInstance();
        var owner = mc.player.getVehicle() instanceof UnitEntity g ? g : null;
        if (stage == 0) {
            ownerId = owner == null ? -1 : owner.getId();
            PacketDistributor.sendToServer(new BareMetalCombatFixturePayload("20034", "visual_boost_no_target"));
            next(1);
        } else if (stage == 1) {
            if (owner != null && owner.getId() != ownerId && owner.hasAppliedUnitDefinition()
                    && owner.getUnitId().equals("20034") && owner.getSourceVisualWeaponBanks().size() == 2
                    && owner.getSyncedAttackFsmState() == AttackState.IDLE
                    && mc.player.getInventory().selected == owner.getWeaponSlot()) {
                ownerId = owner.getId();
                seed = seed(owner, 3, 5);
                KeyMapping.click(mc.options.keyHotbarSlots[1].getKey());
                next(2);
            }
        } else if (owner == null || owner.getId() != ownerId) {
            return fail("owner identity changed");
        } else if (stage == 2 && ready(owner, "20034", 1, 3, 5)) {
            if (linksCorrect(3, 5)) {
                if (!capture(owner, "standard-inactive-partial")) return failures;
                KeyMapping.click(mc.options.keyHotbarSlots[2].getKey()); next(3);
            }
        } else if (stage == 3 && ready(owner, "20034", 2, 3, 5)) {
            boolean correct = true;
            for (int i = 1; i <= 6; i++) correct &= rendered.contains("FUNNEL" + i) == (i <= 3);
            if (correct) {
                if (!capture(owner, "standard-selected-partial")) return failures;
                KeyMapping.click(mc.options.keyHotbarSlots[1].getKey()); next(4);
            }
        } else if (stage == 4 && ready(owner, "20034", 1, 3, 5)) {
            if (linksCorrect(3, 5)) {
                if (!capture(owner, "standard-reselected-partial")) return failures;
                // This form's native target condition is 2: the standard
                // third weapon must be full. Seed that fixture prerequisite,
                // never weaken requestTransform to accept the partial bank.
                seed = seed(owner, 6, 5); next(11);
            }
        } else if (stage == 11 && ready(owner, "20034", 1, 6, 5)) {
            if (linksCorrect(6, 5) && owner.isSourceTransformInputReady()
                    && owner.getMovementFSM().getCurrentState().canTransitionTo(dev.capsulearena.movement.MovementState.TRANSFORM)) {
                if (!capture(owner, "standard-transform-ammo-ready")) return failures;
                KeyMapping.click(ClientSetup.TRANSFORM_KEY.getKey()); next(5);
            }
        } else if (stage == 5 && owner.getUnitId().equals("20035")
                && owner.getSyncedAttackFsmState() == AttackState.IDLE
                && owner.getTransformAnimationAction().isBlank()
                && mc.player.getInventory().selected == owner.getWeaponSlot()) {
            // After real form commit/release, deliberately restore the partial
            // normal-bank fixture for the alternate model's link consumer.
            // This is not a claim of 3 rounds surviving the full-ammo gate.
            seed = seed(owner, 3, 5);
            KeyMapping.click(mc.options.keyHotbarSlots[1].getKey()); next(6);
        } else if (stage == 6 && ready(owner, "20035", 1, 3, 5)) {
            if (linksCorrect(3, 5)) {
                if (!capture(owner, "alternate-inactive-partial")) return failures;
                seed = seed(owner, 3, 0); next(7);
            }
        } else if (stage == 7 && ready(owner, "20035", 1, 3, 0)) {
            if (linksCorrect(3, 0)) {
                if (!capture(owner, "alternate-empty-before-reload")) return failures;
                next(8);
            }
        } else if (stage == 8 && ready(owner, "20035", 1, 3, 6)) {
            if (linksCorrect(3, 6) && owner.isSourceTransformInputReady()
                    && owner.getMovementFSM().getCurrentState().canTransitionTo(dev.capsulearena.movement.MovementState.TRANSFORM)) {
                if (!capture(owner, "alternate-whole-magazine-recovered")) return failures;
                KeyMapping.click(ClientSetup.TRANSFORM_KEY.getKey()); next(9);
            }
        } else if (stage == 9 && owner.getUnitId().equals("20034")
                && owner.getSyncedAttackFsmState() == AttackState.IDLE
                && owner.getTransformAnimationAction().isBlank()
                && mc.player.getInventory().selected == owner.getWeaponSlot()) {
            KeyMapping.click(mc.options.keyHotbarSlots[1].getKey()); next(10);
        } else if (stage == 10 && ready(owner, "20034", 1, 3, 6) && linksCorrect(3, 6)) {
            if (!capture(owner, "standard-return-preserves-banks")) return failures;
            finished = true;
            CapsuleArena.LOGGER.info("[Arena funnel links] PASS eight actual renderer windows, physical key2/key3/R, explicit bank fixtures with full-ammo transform gate, then inactive whole-magazine reload 0->6");
            return failures;
        }
        if (stage > 1 && ticks % 80 == 0)
            CapsuleArena.LOGGER.info("[Arena funnel links] waiting stage={} form={} slot={} carried={} attack={} banks={} draws={}",
                    stage, owner == null ? "" : owner.getUnitId(), renderedSlot,
                    mc.player.getInventory().selected, owner == null ? null : owner.getSyncedAttackFsmState(),
                    owner == null ? List.of() : owner.getSourceVisualWeaponBanks(), rendered);
        return null;
    }
    private static boolean ready(UnitEntity owner, String form, int slot, int standard, int alternate) {
        if (seed != null && seed.isCompletedExceptionally()) { fail("server seed failed"); return false; }
        var banks = owner.getSourceVisualWeaponBanks();
        return seed != null && seed.isDone() && owner.getUnitId().equals(form)
                && renderedForm.equals(form) && renderedSlot == slot && owner.getWeaponSlot() == slot
                && Minecraft.getInstance().player.getInventory().selected == slot
                && owner.getSyncedAttackFsmState() == AttackState.IDLE
                && banks.size() == 2
                && banks.stream().anyMatch(b -> b.form().equals("20034") && !b.alternate() && b.ammo().get(2) == standard)
                && banks.stream().anyMatch(b -> b.form().equals("20035") && b.alternate() && b.ammo().get(2) == alternate);
    }
    private static boolean linksCorrect(int standard, int alternate) {
        // Exact source order: normal RND_1..6, alternate RND_12..7.
        for (int i = 1; i <= 6; i++) {
            // Literal 5285 name table has RND_6 but no RND_1..5.
            // CModel exact-lookup misses are no-ops, never renamed to FUNNELn.
            boolean exists = !renderedForm.equals("20035") || i == 6;
            if (rendered.contains("RND_" + i) != (exists && i > 6-standard)) return false;
        }
        for (int i = 7; i <= 12; i++)
            if (rendered.contains("RND_" + i) != (i < 7+alternate)) return false;
        return true;
    }
    private static CompletableFuture<Void> seed(UnitEntity owner, int normalAmmo, int alternateAmmo) {
        var mc = Minecraft.getInstance();
        int id = owner.getId();
        var dimension = owner.level().dimension();
        var future = new CompletableFuture<Void>();
        mc.getSingleplayerServer().execute(() -> {
            try {
                var serverOwner = (UnitEntity) mc.getSingleplayerServer().getLevel(dimension).getEntity(id);
                for (String form : List.of("20034", "20035")) {
                    var bank = serverOwner.getSourceWeaponBank(form);
                    var states = new ArrayList<>(bank.snapshot());
                    var old = states.get(2);
                    states.set(2, new SourceWeaponBank.SlotState(old.weaponId(),
                            form.equals("20034") ? normalAmmo : alternateAmmo, 0, 0));
                    if (!bank.restore(states)) throw new IllegalStateException("invalid bank fixture " + form);
                }
                future.complete(null);
            } catch (Throwable error) { future.completeExceptionally(error); }
        });
        return future;
    }
    private static boolean capture(UnitEntity owner, String phase) {
        try {
            var mc = Minecraft.getInstance();
            JsonObject row = new JsonObject();
            row.addProperty("phase", phase); row.addProperty("form", owner.getUnitId());
            row.addProperty("slot", owner.getWeaponSlot()); row.addProperty("tick", owner.tickCount);
            row.add("banks", new Gson().toJsonTree(owner.getSourceVisualWeaponBanks()));
            row.add("submittedMeshNodes", new Gson().toJsonTree(rendered));
            try (var image = net.minecraft.client.Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                var path = mc.gameDirectory.toPath().resolve((ContentIdentity.researchPrefix()+"tests/funnel-links-") + phase
                        + "-" + UUID.randomUUID() + ".png");
                Files.createDirectories(path.getParent()); image.writeToFile(path);
                row.addProperty("framebuffer", path.toAbsolutePath().toString());
                row.addProperty("sha256", HexFormat.of().formatHex(
                        java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
            }
            frames.add(row);
            CapsuleArena.LOGGER.info("[Arena funnel links] observed phase={} form={} slot={} banks={} draws={}",
                    phase, owner.getUnitId(), owner.getWeaponSlot(), owner.getSourceVisualWeaponBanks(), rendered);
            return true;
        } catch (Exception error) { fail("capture " + error.getMessage()); return false; }
    }
    private static void next(int next) { stage = next; ticks = 0; }
    private static Integer fail(String message) {
        failures++; finished = true; CapsuleArena.LOGGER.error("[Arena funnel links] FAIL {}", message);
        return failures;
    }
    public static JsonArray frames() { return frames; }
    public static void reset() {
        stage = ticks = failures = 0; ownerId = renderedSlot = -1;
        renderedForm = ""; rendered = List.of(); seed = null; finished = false; frames = new JsonArray();
    }
}
