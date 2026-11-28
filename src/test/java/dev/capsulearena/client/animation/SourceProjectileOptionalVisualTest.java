package dev.capsulearena.client.animation;

import dev.capsulearena.combat.SourceProjectileVisualPlan;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceProjectileOptionalVisualTest {
    @Test void decalOrMissingTextureDoesNotDeclareAnAirborneRibbon() {
        assertTrue(SourceProjectileVisualPlan.compile("","txrs/0804.txr").ribbonTexturePath().isBlank());
        assertTrue(SourceProjectileVisualPlan.compile("","").ribbonTexturePath().isBlank());
        assertEquals("txrs/0100.txr",SourceProjectileVisualPlan.compile("txrs/0100.txr","").ribbonTexturePath());
    }
    @Test void rendererDoesNotInventCrossedVanillaLightningFromCollisionOrHitType() throws Exception {
        String src=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/ArenaProjectileRenderer.java"));
        assertFalse(src.contains("RenderType.lightning()"));assertFalse(src.contains("private static void ribbon("));
        int model=src.indexOf("renderSourceProjectileModel(");
        int gate=src.indexOf("if (visualPlan.ribbonTexturePath().isBlank())");
        assertTrue(model>=0&&gate>model,"literal model/OBS rendering must survive optional-ribbon omission");
        assertTrue(src.contains("declared-texture-unavailable"));
        assertTrue(src.contains("declared-textured-ribbon"));
    }
    @Test void missileQualityPredicateIsStrictAndSeparateFromRayAdmission() {
        for (int level=0;level<=8;level++) {
            assertFalse(SourceProjectileVisualPlan.passesSourceEffectLevelGate(true,level));
            assertTrue(SourceProjectileVisualPlan.passesSourceEffectLevelGate(false,level));
        }
        assertTrue(SourceProjectileVisualPlan.passesSourceEffectLevelGate(true,9));
    }
    @Test void terrainDecalCreationDoesNotInheritFlightAge() throws Exception {
        var visual=SourceProjectileVisualPlan.compile("","txrs/0803.txr",1,2000,12,2);
        int flightAge=60,creationTick=60;
        assertEquals(0,visual.sourceAlphaAtMinecraftAgeTicks(flightAge-creationTick));
        assertEquals(252.0f/255.0f,visual.sourceAlphaAtMinecraftAgeTicks(flightAge+7-creationTick));
        String entity=Files.readString(Path.of("src/main/java/dev/capsulearena/entity/ArenaProjectileEntity.java"));
        String renderer=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/ArenaProjectileRenderer.java"));
        assertFalse(entity.contains("recordClientDecalSamples("));
        assertTrue(entity.contains("clientTerrainDecalBirthTick = tickCount;"));
        String runtime=Files.readString(Path.of("src/main/java/dev/capsulearena/client/render/SourceTerrainDecalRuntime.java"));
        assertFalse(renderer.contains("renderSourceDecalSamples"),"carrier must not draw the independent scene object again");
        assertTrue(runtime.contains("p.getClientTerrainDecalBirthTick()"));
        assertTrue(runtime.contains("minecraftDecalRetentionTicks()"));
        assertTrue(runtime.contains("ArenaRenderTypes.terrainDecal(texture)"));
    }
    @Test void funnelInlineTerrainAdmissionIsIndependentAndStrict() {
        var p=SourceProjectileVisualPlan.compile("","txrs/0803.txr",1,2000,12,2);
        for(int level=0;level<=4;level++)assertFalse(p.admitsFunnelTerrainDecal(true,level,0,true,true));
        assertTrue(p.admitsFunnelTerrainDecal(true,5,1750,false,true));
        assertFalse(p.admitsFunnelTerrainDecal(true,5,Math.nextUp(1750.0),false,true));
        assertTrue(p.admitsFunnelTerrainDecal(true,5,1751,true,true));
        assertFalse(p.admitsFunnelTerrainDecal(false,5,0,true,true));
        assertFalse(p.admitsFunnelTerrainDecal(true,5,0,true,false));
        for(double distance:new double[]{-1,Double.NaN,Double.POSITIVE_INFINITY})
            assertFalse(p.admitsFunnelTerrainDecal(true,5,distance,true,true));
        assertFalse(SourceProjectileVisualPlan.compile("","").admitsFunnelTerrainDecal(true,5,0,true,true));
    }
    @Test void sceneResetOwnsIndependentDecalsNotNormalEntityRemoval() throws Exception {
        String batch=Files.readString(Path.of("src/main/java/dev/capsulearena/test/ArenaBareMetalBatchSession.java"));
        String runtime=Files.readString(Path.of("src/main/java/dev/capsulearena/client/render/SourceTerrainDecalRuntime.java"));
        assertTrue(batch.contains("SourceTerrainDecalRuntime.clearOwned(removedFixtureIds)"));
        assertTrue(batch.contains("retained scenario-owned independent type6"));
        assertTrue(runtime.contains("ADMITTED.removeAll(removed)"));
        assertTrue(runtime.contains("draws=draws.stream().filter"));
        assertTrue(runtime.contains("forgetProducer(UUID producer){ADMITTED.remove(producer);}"),"normal projectile death must not destroy native independent decal");
    }
}
