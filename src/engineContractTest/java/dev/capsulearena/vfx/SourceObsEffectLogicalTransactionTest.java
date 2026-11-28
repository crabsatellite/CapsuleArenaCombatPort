package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import dev.capsulearena.animation.obs.ObsDataStore;
import dev.capsulearena.client.animation.AnimationBinding;
import dev.capsulearena.client.animation.SourceWorldLogicalClock;
import dev.capsulearena.client.model.BakedArenaModel;
import dev.capsulearena.format.ZoaModParser;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Real CEffect, emitter, manager and actual parsed model-node caches. No world,
 * GL, sound device or native target is launched. These tests do NOT certify a
 * renderer/model scheduler: the new transaction is not yet wired to one. */
class SourceObsEffectLogicalTransactionTest {
    private static SourceWorldLogicalClock.Frame admitted() {
        var world = new Object();
        var clock = new SourceWorldLogicalClock(world);
        var frame = clock.begin(world, 1, 1, false);
        assertEquals(SourceWorldLogicalClock.Status.ADMITTED, frame.status());
        return frame;
    }

    private static ArenaEffectDef definition(int option) {
        return definition(option, 1);
    }
    private static ArenaEffectDef definition(int option, int coordinateMode) {
        return ArenaEffectDef.builder().sourcePath("supplied-c57a20-transaction")
                .trailerFlag38(option).trailerFlag39(coordinateMode).effectFlag0C(true)
                .addEmitter(ArenaEmitterDef.builder().maxParticles(1)
                        .automaticInitialSpawning(false).initialParticlesPerSecond(0)
                        .particlesPerSecond(0).lifetimeMin(1).lifetimeMax(1)
                        .autoDestroy(false).autoReset(false).build()).build();
    }

    private static final class Driver implements SourceObsEffectLogicalTransaction.Driver {
        final ArenaEffect effect;
        final List<String> calls = new ArrayList<>();
        final List<Integer> logicalBits = new ArrayList<>();
        final AnimationBinding binding;
        final String node;
        boolean attachSucceeds = true;
        boolean published;

        Driver(int option) throws Exception {
            this(option, 1);
        }
        Driver(int option, int coordinateMode) throws Exception {
            effect = new ArenaEffect(-2119101, -1, definition(option, coordinateMode), Vec3.ZERO);
            var bytes = Files.readAllBytes(Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/0209.mod")));
            var parsed = ZoaModParser.parse(bytes, "0209.mod");
            var model = new BakedArenaModel(parsed, ObsDataStore.parse(bytes, parsed.getKudizOffset()));
            binding = AnimationBinding.sourceModelLoadedPose(model);
            node = model.getAllBones().getFirst().name;
            // Explicit supplied preceding cache, not ANI sampling or a historic
            // reaction-pose reconstruction. Later materialization uses THIS binding.
            var world = binding.copyCurrentWorldPose();
            for (var matrix : world) { matrix[12] = 80; matrix[13] = 120; matrix[14] = -40; }
            binding.restoreCurrentWorldPose(world);
            effect.setSourceModelResourceOwned(true);
            effect.setSourceModelParked(true);
        }
        public void detach() { calls.add("detach"); effect.detachFromBone(); }
        public void forcedRestore() { calls.add("restore"); effect.forcedRestoreSourceController(); }
        public boolean logical(float seconds) {
            calls.add(effect.isBoneAttached() ? "logical-attached" : "logical-detached");
            logicalBits.add(Float.floatToRawIntBits(seconds));
            return effect.updateSourceLogical(seconds);
        }
        public boolean attachLiteralNode() {
            calls.add("attach");
            if (!attachSucceeds) return false;
            effect.attachToBone(binding, node, .15f, 0, new Vec3(7, 8, 9), 0);
            effect.setSourceModelParked(false);
            return true;
        }
        public void publishTracking() { calls.add("publish"); published = true; }
    }

    @Test void typeTwoFirstInitReadsThenCurrentLiveCachedParentBeforePose() throws Exception {
        var d = new Driver(3, 0); var frame = admitted();
        var result = SourceObsEffectLogicalTransaction.attach(frame, 2, 3, d);
        assertEquals(List.of("detach", "attach", "logical-attached", "publish"), d.calls);
        assertTrue(result.attached()); assertFalse(result.detachedLogicalCalled());
        assertFalse(result.forcedRestoreCalled()); assertTrue(d.published);
        assertEquals(List.of(frame.logicalBits()), d.logicalBits);
        assertEquals(frame.logicalSeconds(), d.effect.getSourceLogicalLifetimeSeconds());
        assertEquals(.001f, d.effect.getElapsedTime());
        var initializedWorld = d.effect.stateSnapshot().committedWorld();
        var pose = d.binding.copyCurrentWorldPose();
        for (var matrix : pose) matrix[12] += 200;
        d.binding.restoreCurrentWorldPose(pose);
        d.effect.updateSourceLogical(frame.logicalSeconds());
        assertEquals(initializedWorld, d.effect.stateSnapshot().committedWorld(),
                "initialized BFD450 must not eagerly resample the live parent");
        d.effect.advanceRenderQueue(0);
        assertNotEquals(initializedWorld, d.effect.stateSnapshot().committedWorld(),
                "later queue reads the same live binding after pose materialization");
    }

    @Test void typeSixOptionThreeFirstInitializesDetachedAndReusesExactBits() throws Exception {
        var d = new Driver(3); var frame = admitted();
        var result = SourceObsEffectLogicalTransaction.attach(frame, 6, 3, d);
        assertEquals(List.of("detach", "logical-detached", "attach", "logical-attached", "publish"), d.calls);
        assertTrue(result.detachedLogicalCalled()); assertFalse(result.forcedRestoreCalled());
        assertEquals(List.of(frame.logicalBits(), frame.logicalBits()), d.logicalBits);
        assertEquals(frame.logicalSeconds() + frame.logicalSeconds(), d.effect.getSourceLogicalLifetimeSeconds());
        assertEquals(.001f, d.effect.getElapsedTime());
        assertEquals(1, d.effect.getEmitters().getFirst().getSourceResetCount());
        var local = new ArenaEffect(-2119102, -1, definition(3), Vec3.ZERO);
        local.setSourceModelResourceOwned(true); local.setSourceModelParked(true);
        local.updateSourceLogical(frame.logicalSeconds());
        assertEquals(local.stateSnapshot().committedWorld(), d.effect.stateSnapshot().committedWorld(),
                "the second logical call must not replace detached first-Init world");
        d.effect.advanceRenderQueue(0);
        assertEquals(local.stateSnapshot().committedWorld(), d.effect.stateSnapshot().committedWorld(),
                "mode1's persistent latch must survive the attached render queue too");
    }

    @Test void nonThreeForcedRestorePrecedesOnlyAttachedLogicalCall() throws Exception {
        for (int option : new int[]{0, 1, 2, 4}) {
            var d = new Driver(option); var frame = admitted();
            var result = SourceObsEffectLogicalTransaction.attach(frame, 6, option, d);
            assertEquals(List.of("detach", "restore", "attach", "logical-attached", "publish"), d.calls);
            assertFalse(result.detachedLogicalCalled()); assertTrue(result.forcedRestoreCalled());
            assertEquals(1, d.effect.stateSnapshot().restores());
            assertEquals(List.of(frame.logicalBits()), d.logicalBits);
        }
    }

    @Test void optionThreeTestsRealDetachedUpdateReturnNotStaleActiveFlag() throws Exception {
        var d = new Driver(3); var frame = admitted();
        d.effect.updateSourceLogical(1.17f); // native deadline max emitter life * 1.2
        assertTrue(d.effect.isSourceLogicalActive());
        var result = SourceObsEffectLogicalTransaction.attach(frame, 6, 3, d);
        assertEquals(List.of("detach", "logical-detached", "restore", "attach", "logical-attached", "publish"), d.calls);
        assertTrue(result.forcedRestoreCalled());
        assertEquals(List.of(frame.logicalBits(), frame.logicalBits()), d.logicalBits);
        assertEquals(1, d.effect.stateSnapshot().restores());
    }

    @Test void failedLiteralAttachNeverPublishesOrRunsAttachedLogicalHalf() throws Exception {
        for (int type : new int[]{2, 6}) {
            var d = new Driver(3); d.attachSucceeds = false;
            var result = SourceObsEffectLogicalTransaction.attach(admitted(), type, 3, d);
            assertFalse(result.attached()); assertFalse(d.effect.isBoneAttached()); assertFalse(d.published);
            assertEquals(type == 2 ? List.of("detach", "attach")
                    : List.of("detach", "logical-detached", "attach"), d.calls);
            assertEquals(type == 6, d.effect.isSourceInitialized());
        }
    }

    @Test void inactiveAttachedLogicalReturnDoesNotCancelNativeTrackingPublication() throws Exception {
        var d = new Driver(3); var frame = admitted();
        d.effect.updateSourceLogical(1.19f);
        assertTrue(d.effect.isSourceLogicalActive());
        var result = SourceObsEffectLogicalTransaction.attach(frame, 2, 3, d);
        assertFalse(d.effect.isSourceLogicalActive());
        assertTrue(result.attached()); assertTrue(d.published);
        assertEquals(List.of("detach", "attach", "logical-attached", "publish"), d.calls);
        assertEquals(List.of(frame.logicalBits()), d.logicalBits);
        assertEquals(0, d.effect.stateSnapshot().restores());
    }

    @Test void nonAdmittedPausedAndInvalidTypeRejectBeforeAnyMutation() throws Exception {
        var world = new Object(); var clock = new SourceWorldLogicalClock(world);
        var absent = clock.begin(world, 1, 0, false);
        var paused = clock.begin(world, 2, 1, true);
        for (var frame : List.of(absent, paused)) {
            var d = new Driver(3); var before = d.effect.stateSnapshot();
            assertThrows(IllegalStateException.class,
                    () -> SourceObsEffectLogicalTransaction.attach(frame, 6, 3, d));
            assertTrue(d.calls.isEmpty()); assertEquals(before, d.effect.stateSnapshot());
        }
        var d = new Driver(3); var before = d.effect.stateSnapshot();
        assertThrows(IllegalArgumentException.class,
                () -> SourceObsEffectLogicalTransaction.attach(admitted(), 3, 3, d));
        assertTrue(d.calls.isEmpty()); assertEquals(before, d.effect.stateSnapshot());
    }

    @Test void permanentOwnerSeparatesActualManagerQueueFromLogicalLifetime() {
        var manager = ArenaEffectManager.getInstance(); int actor = 2119103;
        int migrated = manager.createEffect(definition(3), actor, Vec3.ZERO);
        int legacy = manager.createEffect(definition(3), actor, Vec3.ZERO);
        try {
            var owned = manager.getEffect(migrated); var ordinary = manager.getEffect(legacy);
            owned.setSourceModelResourceOwned(true); var bank = new Object();
            var beforeOwnership = owned.stateSnapshot();
            owned.claimSourceModelLogicalOwner(bank);
            assertNotEquals(beforeOwnership, owned.stateSnapshot());
            assertTrue(owned.stateSnapshot().logicalOwnerIdentity().matches(bank));
            assertThrows(IllegalStateException.class, () -> owned.setSourceModelResourceOwned(false));
            owned.claimSourceModelLogicalOwner(bank); // same exact generation is idempotent
            assertTrue(owned.belongsToSourceModelLogicalOwner(bank));
            assertFalse(owned.belongsToSourceModelLogicalOwner(new Object()));
            assertThrows(IllegalStateException.class, () -> owned.claimSourceModelLogicalOwner(new Object()));
            assertThrows(IllegalStateException.class, () -> ordinary.claimSourceModelLogicalOwner(bank));
            owned.updateSourceLogical(.05f);
            manager.advanceRenderFrame(.2f);
            manager.advanceRenderFrame(0); // valid queue remainder, not missing publication
            assertEquals(.05f, owned.getSourceLogicalLifetimeSeconds());
            assertEquals(.201f, owned.getElapsedTime(), 1e-6f);
            assertEquals(.2f, ordinary.getSourceLogicalLifetimeSeconds());
            assertThrows(IllegalStateException.class, () -> owned.advanceRenderFrame(.1f));
            manager.tick(.1f); // explicit queue step cannot steal logical ownership either
            assertEquals(.05f, owned.getSourceLogicalLifetimeSeconds());
            owned.setSourceModelParked(true);
            var parked = owned.stateSnapshot(); manager.advanceRenderFrame(.2f);
            assertEquals(parked, owned.stateSnapshot());
            owned.setSourceModelParked(false); owned.forcedRestoreSourceController();
            owned.resetSourceController(); owned.detachFromBone();
            assertTrue(owned.belongsToSourceModelLogicalOwner(bank), "restore/reset/detach cannot switch clocks");
        } finally { manager.cleanup(actor); }
        assertTrue(manager.getEffectsForEntity(actor).isEmpty());
    }
}
