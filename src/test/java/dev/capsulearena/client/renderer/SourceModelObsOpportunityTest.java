package dev.capsulearena.client.renderer;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

/** Wiring only; actual renderer duplicate/preview and attack cases remain the
 * required runtime lane. Native C59700 scheduling is not supplied by this test. */
class SourceModelObsOpportunityTest {
    @Test void primaryAndSecondaryQueriesRequireTheActualScheduledModelOpportunity() throws Exception {
        String source=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java")).replace("\r\n","\n");
        assertTrue(source.contains("boolean advancePresentation=modelFrame!=null&&modelFrame.scheduled()"));
        assertTrue(source.contains("if (!logicalModel && binding != null && advancePresentation)\n            dispatchObsAnimationEvents("));
        assertTrue(source.contains("if(!logicalModel&&binding!=null&&advancePresentation)dispatchSourceMovementEvents("));
        int select=source.indexOf("var upper=selectObsAnimationEvents(");
        int lower=source.indexOf("var lower=selectSourceMovementEvents(",select);
        int preflight=source.indexOf("MechVfx.prepareObsLogicalPass(",lower);
        int base=source.indexOf("pass.beginBase()",preflight);
        int main=source.indexOf("upper.execute(entity,pass)",base);
        int movement=source.indexOf("lower.execute(entity,pass)",main);
        int finish=source.indexOf("pass.finish()",movement);
        int commit=source.indexOf("upper.commit().run()",finish);
        int pose=source.indexOf("animState.mixer.sample(animState.pose)",commit);
        assertTrue(select>0&&lower>select&&preflight>lower&&base>preflight&&main>base&&movement>main&&finish>movement&&commit>finish&&pose>commit);
        assertTrue(source.substring(select,pose).contains("ordinaryBank.fault()"),"partial failure cannot reenter legacy");
        assertFalse(source.contains("(inWorldRender||entity.getActiveSourceFormPresentationSequence()==0)"));
    }
    @Test void skippedDrawsDoNotOverwriteAuthoritativeFramesBeforeTheNextObsInterval() throws Exception {
        String source=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        int receipt=source.indexOf("var modelFrame=inWorldRender?");
        int begin=source.indexOf("if(advancePresentation){",receipt);
        int end=source.indexOf("} // one scheduled MODEL command/clock transaction",begin);
        assertTrue(receipt>=0&&begin>receipt&&end>begin);
        String sample=source.substring(begin,end);
        for(String owner:new String[]{"reactionClock != null","transformClock!=null","itemClock!=null", "delayedActionClock!=null","sourceJumpPose||"})
            assertTrue(sample.contains(owner),"authoritative clock bypasses MODEL opportunity: "+owner);
        for(String writer:new String[]{"animState.needsInit=true", "animState.mixer.playImmediate", "animState.playbackEpoch++", "animState.obsPreviousAdvanceFrame =", "entity.acknowledgeSourceJumpPresentation"})
            assertTrue(sample.contains(writer),"action/cursor writer outside the actual MODEL transaction: "+writer);
        assertTrue(source.contains("if(advancePresentation)updateSourceMovementLayer("));
        assertTrue(source.contains("if(advancePresentation&&restoreJumpClock&&"));
        assertTrue(source.contains("if(advancePresentation)animState.reactionDrawSourceUpdates="));
        assertTrue(source.contains("if (activeClip != null && advancePresentation)"));
        assertTrue(source.contains("binding.restoreCurrentWorldPose(retainedWorld)"));
        assertTrue(source.contains("if(binding!=null&&primary.getClip()!=null)animState.parkedPlayback.put("),
                "a render-only loaded binding is not an admitted playback snapshot");
    }
    @Test void oneShotVisibilityWeaponResetAndSkillWritersRemainInsideTheSameScheduledBlock() throws Exception {
        String source=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        int reset=source.indexOf("MechVfx.consumeWeaponSelectionEffects(entity,");
        int gate=source.lastIndexOf("if(advancePresentation){",reset);
        int open=source.indexOf('{',gate),depth=1,end=open+1;
        for(;end<source.length()&&depth>0;end++){
            char c=source.charAt(end);if(c=='{')depth++;else if(c=='}')depth--;
        }
        assertTrue(gate>=0&&end>reset&&depth==0);
        String body=source.substring(open,end);
        for(String writer:new String[]{"visibilityState.update(","visibilityState.consumeScript(",
                "MechVfx.consumeWeaponSelectionEffects(","animState.skillMaterials.synchronize("})assertTrue(body.contains(writer),writer);
        assertTrue(end<source.indexOf("dispatchObsAnimationEvents(entity, def, model, modelLoc, animState)"));
    }
}
