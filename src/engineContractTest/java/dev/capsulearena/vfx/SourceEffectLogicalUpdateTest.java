package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.*;

/** Real CEffect/emitter objects, supplied native controller fields, no world/GL.
 * Does not authenticate the legacy renderer's logical callback scheduling. */
class SourceEffectLogicalUpdateTest {
    @Test void immutableStateReadsCannotInitializeAdvanceResetOrPublishWorldState(){
        var effect=effect();effect.setSourceModelResourceOwned(true);effect.setSourceModelParked(true);
        var before=effect.stateSnapshot();
        assertTrue(before.identity().matches(effect));assertTrue(before.definitionIdentity().matches(effect.def));
        assertFalse(before.initialized());assertFalse(before.firstTruthUpdatePresent());assertEquals(16,before.committedWorld().size());
        for(int i=0;i<10;i++)assertEquals(before,effect.stateSnapshot());
        assertEquals(0,effect.getSourceLogicalLifetimeSeconds());assertEquals(0,effect.getElapsedTime());
        assertEquals(0,effect.getEmitters().getFirst().getSourceResetCount());assertTrue(effect.isSourceModelParked());
        effect.setSourceAttachmentTransform(new Vec3(-0d,2,3),new Vec3(4,5,6),new Vec3(2,3,4));
        var after=effect.stateSnapshot();assertNotEquals(before,after);
        assertEquals(Double.doubleToRawLongBits(0),before.pendingPosition().getFirst());
        assertEquals(Double.doubleToRawLongBits(-0d),after.pendingPosition().getFirst());
        assertThrows(UnsupportedOperationException.class,()->after.pendingPosition().set(0,123L));
        assertFalse(effect.isSourceInitialized());assertEquals(before.committedWorld(),effect.stateSnapshot().committedWorld());
    }
    @Test void effectSnapshotsPreserveIdentityAndDoNotFollowLaterControllerWrites(){
        var effect=effect();var before=effect.stateSnapshot();var peer=effect();
        assertFalse(before.identity().matches(peer));
        effect.updateSourceLogical(.05f);effect.resetSourceController();effect.forcedRestoreSourceController();
        var after=effect.stateSnapshot();
        assertEquals(0,before.resets());assertEquals(0,before.restores());assertFalse(before.initialized());
        assertEquals(1,after.resets());assertEquals(1,after.restores());assertTrue(after.initialized());
        assertTrue(after.identity().matches(effect));assertNotEquals(before,after);
    }
    @Test void logicalPhaseInitializesHiddenEmitterEvenWhenChildRenderIsSuppressed() throws Exception {
        var effect = effect();
        effect.setSourceChildRenderAdmission(false);
        var emitter = effect.getEmitters().getFirst();
        Field hidden = ArenaEmitter.class.getDeclaredField("sourceHidden");
        hidden.setAccessible(true);
        hidden.setBoolean(emitter, true); // supplied +178=1, +1A0=0 boundary

        effect.advanceRenderFrame(.05f);

        // BFD450 checks +1A0, not +178. Its Init/Reset happens even though
        // Init's recursive TruthUpdate skipped this hidden emitter.
        assertTrue(effect.isSourceInitialized());
        assertTrue(emitter.isSourceInitialized(), "BFD450 omitted hidden emitter Init");
        assertEquals(1, emitter.getSourceResetCount());
        assertFalse(emitter.isSourceHidden());
        assertEquals(.05f, effect.getSourceLogicalLifetimeSeconds());
        assertEquals(.001f, effect.getElapsedTime());
        assertEquals(0f, emitter.getElapsedTime(), "hidden TruthUpdate must not advance emitter timers");
        assertFalse(effect.wasSourceRenderQueueEntered());
    }

    @Test void directLogicalCallInitializesDetachedParkedResourceWithoutUnparkingIt() {
        var effect = effect();
        effect.setSourceModelParked(true);
        effect.tick(.25f);
        assertFalse(effect.isSourceInitialized());

        assertTrue(effect.updateSourceLogical(.05f));

        assertTrue(effect.isSourceModelParked());
        assertTrue(effect.isSourceInitialized());
        assertEquals(.001f, effect.getElapsedTime());
        assertEquals(.05f, effect.getSourceLogicalLifetimeSeconds());
        assertFalse(effect.isBoneAttached());
        assertFalse(effect.isRenderEnabled());
    }

    @Test void repeatedLogicalCallsAreNotDeduplicatedAndDoNotRepeatTruthInit() {
        var effect = effect();
        effect.updateSourceLogical(.05f);
        var init = effect.getFirstTruthUpdateSnapshot();
        effect.updateSourceLogical(.05f);
        assertEquals(.1f, effect.getSourceLogicalLifetimeSeconds());
        assertEquals(.001f, effect.getElapsedTime());
        assertSame(init, effect.getFirstTruthUpdateSnapshot());
        assertEquals(1, effect.getEmitters().getFirst().getSourceResetCount());
    }

    @Test void renderQueueDoesNotAdvanceLogicalLifetime() {
        var effect = effect();
        effect.updateSourceLogical(.05f);
        effect.advanceRenderQueue(.45f);
        assertEquals(.05f, effect.getSourceLogicalLifetimeSeconds());
        assertEquals(.451f, effect.getElapsedTime(), 1e-6f);
    }

    @Test void requiredParentPushDoesNotBlockIndependentLogicalUpdate(){
        var effect=effect();effect.requireSourceParentPush(new Object());
        effect.updateSourceLogical(.05f);float elapsed=effect.getElapsedTime();
        effect.advanceRenderQueue(.4f);effect.updateSourceLogical(.05f);
        assertEquals(.1f,effect.getSourceLogicalLifetimeSeconds());assertEquals(elapsed,effect.getElapsedTime());
        assertFalse(effect.wasSourceRenderQueueEntered());assertFalse(effect.isRenderEnabled());
    }

    @Test void exactPhysicalParentPushIsFrameLocalAndDoesNotResetControllers()throws Exception{
        byte[] bytes=java.nio.file.Files.readAllBytes(java.nio.file.Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/models/3979.mod")));
        var model=new dev.capsulearena.client.model.BakedArenaModel(dev.capsulearena.format.ZoaModParser.parse(bytes,"3979.mod"),null);
        var binding=dev.capsulearena.client.animation.AnimationBinding.sourceModelLoadedPose(model);
        var effect=effect();var owner=new Object();effect.requireSourceParentPush(owner);
        effect.attachToBone(binding,"beamsword01",.15f,model.getMinY(),Vec3.ZERO,0);effect.updateSourceLogical(.05f);
        var init=effect.getFirstTruthUpdateSnapshot();long resets=effect.getEmitters().getFirst().getSourceResetCount();
        effect.admitSourceParentPush(new Object(),true);assertFalse(effect.wasSourceParentPushAdmitted());
        effect.admitSourceParentPush(owner,false);assertFalse(effect.wasSourceParentPushAdmitted());
        effect.admitSourceParentPush(owner,true);effect.advanceRenderQueue(.1f);assertTrue(effect.isRenderEnabled());
        float elapsed=effect.getElapsedTime();effect.beginSourceParentPushFrame();effect.advanceRenderQueue(.4f);
        assertEquals(elapsed,effect.getElapsedTime());assertFalse(effect.isRenderEnabled());
        effect.admitSourceParentPush(owner,true);effect.advanceRenderQueue(.1f);
        assertEquals(elapsed+.1f,effect.getElapsedTime(),1e-6f);assertSame(init,effect.getFirstTruthUpdateSnapshot());
        assertEquals(resets,effect.getEmitters().getFirst().getSourceResetCount());
        effect.detachFromBone();assertFalse(effect.wasSourceParentPushAdmitted());
        effect.admitSourceParentPush(owner,true);assertFalse(effect.wasSourceParentPushAdmitted());
    }

    @Test void anEntityCleanupTagDoesNotTurnIndependentEffectIntoAChild(){
        var independent=new ArenaEffect(-2101803,42,effect().def,Vec3.ZERO);independent.updateSourceLogical(.05f);float elapsed=independent.getElapsedTime();
        independent.beginSourceParentPushFrame();independent.admitSourceParentPush(new Object(),false);independent.advanceRenderQueue(.1f);
        assertFalse(independent.requiresSourceParentPush());assertTrue(independent.wasSourceRenderQueueEntered());
        assertEquals(elapsed+.1f,independent.getElapsedTime(),1e-6f);
    }

    @Test void logicalReturnUsesCumulativeEffectAgeNotParticlePoolOrRenderAge() {
        var definition = ArenaEffectDef.builder().effectFlag0C(true)
                .sourcePath("supplied-logical-lifetime")
                .addEmitter(ArenaEmitterDef.builder().maxParticles(1)
                        .automaticInitialSpawning(false).initialParticlesPerSecond(0)
                        .particlesPerSecond(0).lifetimeMin(.1f).lifetimeMax(.1f).build()).build();
        var effect = new ArenaEffect(-2101802, -1, definition, Vec3.ZERO);
        assertTrue(effect.updateSourceLogical(.05f));
        assertTrue(effect.updateSourceLogical(.05f));
        assertFalse(effect.updateSourceLogical(.05f));
        assertEquals(0, effect.activeParticleCount());
        assertEquals(.001f, effect.getElapsedTime());
    }

    @Test void invalidLogicalValuesCannotPartiallyInitializeOrMutateEffect() {
        for (float delta : new float[]{Float.NaN, Float.POSITIVE_INFINITY, -1}) {
            var effect = effect();
            assertThrows(IllegalArgumentException.class, () -> effect.updateSourceLogical(delta));
            assertFalse(effect.isSourceInitialized());
            assertEquals(0, effect.getSourceLogicalLifetimeSeconds());
            assertEquals(0, effect.getElapsedTime());
        }
    }

    private static ArenaEffect effect() {
        var emitter = ArenaEmitterDef.builder().maxParticles(1)
                .automaticInitialSpawning(false).initialParticlesPerSecond(0)
                .particlesPerSecond(0).lifetimeMin(1).lifetimeMax(1)
                .autoDestroy(false).autoReset(false).build();
        return new ArenaEffect(-2101801, -1, ArenaEffectDef.builder()
                .sourcePath("supplied-bfd450-logical-controller")
                .addEmitter(emitter).build(), Vec3.ZERO);
    }
}
