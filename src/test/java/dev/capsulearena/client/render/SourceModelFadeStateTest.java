package dev.capsulearena.client.render;

import dev.capsulearena.content.ContentIdentity;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceModelFadeStateTest {
    @Test void everyOriginalSetterAndArithmeticObservationMatchesBitForBit() throws Exception {
        var oracle=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"model-fade.json")))).getAsJsonObject();
        int rows=0;
        for(var nativeFile:oracle.getAsJsonArray("native")){
            var f=nativeFile.getAsJsonObject();byte[] bytes=Files.readAllBytes(Path.of(f.get("stdoutPath").getAsString()));
            assertEquals(f.get("stdoutSha256").getAsString(),HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
            SourceModelFadeState state=null;
            for(String line:new String(bytes,java.nio.charset.StandardCharsets.UTF_8).split("\\R")){
                if(!line.startsWith("fade,"))continue;
                String[] values=line.split(",");int caseId=Integer.parseInt(values[1]),step=Integer.parseInt(values[2]);
                if(step==0){var input=oracle.getAsJsonArray("cases").get(caseId).getAsJsonArray();state=new SourceModelFadeState();
                    state.program(input.get(0).getAsFloat(),1,1);
                    state.program(input.get(1).getAsFloat(),input.get(2).getAsFloat(),input.get(3).getAsFloat());
                }else state.advance(1);
                var sample=state.snapshot();
                assertEquals((int)Long.parseUnsignedLong(values[3],16),Float.floatToRawIntBits(sample.current()),line);
                assertEquals((int)Long.parseUnsignedLong(values[4],16),Float.floatToRawIntBits(sample.target()),line);
                assertEquals((int)Long.parseUnsignedLong(values[5],16),Float.floatToRawIntBits(sample.delta()),line);
                assertEquals(values[6].equals("1"),sample.active(),line);assertEquals("0",values[7]);rows++;
            }
        }assertEquals(1560,rows);
    }
    @Test void sameAssetModelsRetainIndependentFadeProgramsAcrossBankSwaps() {
        var bank=new SourceModelAppearanceBank();var asset=new Object();
        var normal=bank.resolve("normal",asset,List::of);var alternate=bank.resolve("alternate",asset,List::of);
        normal.fade().program(.7f,0,-.07f);normal.fade().advance(3);var parked=normal.fade().snapshot();
        alternate.fade().program(.2f,1,.02f);alternate.fade().advance(10);
        assertEquals(parked,bank.resolve("normal",asset,List::of).fade().snapshot());
        assertNotEquals(normal.fade().current(),alternate.fade().current());
    }
    @Test void neutralUnitStateDoesNotCancelAnObsFadeButRealStealthTransitionsUseTheSameChannel() {
        var state=new SourceModelFadeState();state.program(1,0,-.07f);long commands=state.snapshot().commands();
        state.consumeUnitProducer(false,"NONE",1,.02f);state.advance(4);
        assertEquals(commands,state.snapshot().commands());assertEquals(0,state.snapshot().target());
        state.consumeUnitProducer(true,"stealth-enemy",.1f,.02f);
        assertEquals(.1f,state.snapshot().target());assertTrue(state.snapshot().delta()<0);
        state.consumeUnitProducer(false,"NONE",1,.02f);
        assertEquals(1,state.snapshot().target());assertTrue(state.snapshot().delta()>0);
    }
    @Test void bulkLogicalCatchupPreservesRepeatedFloatRoundingAndZeroDeltaFixedPoints() {
        var bulk=new SourceModelFadeState();var single=new SourceModelFadeState();
        bulk.program(0,1,.02f);single.program(0,1,.02f);bulk.advance(50);for(int k=0;k<50;k++)single.advance(1);
        assertEquals(single.snapshot(),bulk.snapshot());assertTrue(bulk.current()<1);assertTrue(bulk.snapshot().active());
        bulk.advance(1);assertEquals(1,bulk.current());assertFalse(bulk.snapshot().active());
        bulk.program(.4f,.2f,0);bulk.advance(1_000_000);assertEquals(.4f,bulk.current());assertTrue(bulk.snapshot().active());
    }
    @Test void stealthCommandsKeepTheirNativeSignEvenWhenAnotherWriterCrossedTheTarget() {
        var state=new SourceModelFadeState();state.program(0,0,0);
        state.consumeUnitProducer(true,"custom-ally",.2f,.02f);
        assertEquals(-.02f,state.snapshot().delta());
        assertEquals(0,state.current());state.advance(1);
        assertEquals(.2f,state.current());assertFalse(state.snapshot().active());
        long commands=state.snapshot().commands();
        state.consumeUnitProducer(true,"custom-ally",.2f,.02f);
        assertEquals(commands,state.snapshot().commands());
        state.program(1.2f,1.2f,0);
        state.consumeUnitProducer(false,"NONE",1,.02f);state.advance(1);
        assertEquals(.02f,state.snapshot().delta());assertEquals(1,state.current());
    }
    @Test void itemReactionWriterIsNotImmediatelyOverwrittenByTheUnchangedBaseStealthProducer(){
        var state=new SourceModelFadeState();state.consumeUnitProducer(true,"item21-enemy",0,.02f);state.advance(60);
        state.consumeItemReaction(1,true,true);assertEquals(.1f,state.snapshot().target());assertEquals(.02f,state.snapshot().delta());
        for(int k=0;k<10;k++){
            state.consumeUnitProducer(true,"item21-enemy",0,.02f);state.consumeItemReaction(1,true,true);state.advance(1);
        }
        assertEquals(.1f,state.current());long commands=state.snapshot().commands();
        state.consumeItemReaction(1,false,true);assertEquals(-.02f,state.snapshot().delta());state.advance(10);
        assertEquals(0,state.current());assertEquals(commands+1,state.snapshot().commands());
    }
    @Test void repeatedContactReentersButHeldDoesNotAndSkippedInitCannotBeReplayedOnItemActivation(){
        var state=new SourceModelFadeState();state.consumeItemReaction(3,true,false);
        state.consumeItemReaction(3,true,true);assertEquals(0,state.snapshot().commands());
        state.consumeItemReaction(4,true,true);assertEquals(1,state.snapshot().commands());
        state.consumeItemReaction(4,true,true);assertEquals(1,state.snapshot().commands());
        state.consumeItemReaction(5,true,true);assertEquals(2,state.snapshot().commands());
        state.consumeItemReaction(4,false,true);assertEquals(2,state.snapshot().commands());
        state.consumeItemReaction(5,false,false);state.consumeItemReaction(5,false,true);
        assertEquals(2,state.snapshot().commands());
    }
    @Test void actualClientProbeWaitsForAnExactPosedBindingAndCountsRealBirthDraws() throws Exception {
        String item=Files.readString(Path.of("src/main/java/dev/capsulearena/test/ArenaItemReactionOpacityClientTest.java"));
        int pose=item.indexOf("MechVfx.exactSourceNodeWorldPosition(owner, attachmentBone)");
        int attach=item.indexOf("effectId = MechVfx.attachObsEffect(");
        assertTrue(pose>=0&&attach>pose,"resolved body ID is not an actual posed attachment fence");
        assertFalse(item.contains(".setSourceCombatItemStatusTicks("));
        assertFalse(item.contains("actor.setInvulnerable(true)"));
        assertTrue(item.contains("actor.isAlive()&&!actor.isInvulnerable()"));
        String service=Files.readString(Path.of("src/main/java/dev/capsulearena/test/ArenaFormServiceClientTest.java"));
        assertTrue(service.contains("BIRTH_DRAWS.size()<3"));
        assertTrue(service.contains("SETTLED_DRAWS.size()>=3"));
        assertTrue(service.contains("!token.equals(lastDrawToken)"));
    }
    @Test void sourceFadeBridgeAndFinalPublicationAreNotAnInertCallOrSecondAlphaMultiplier() throws Exception {
        String client=Files.readString(Path.of("src/main/java/dev/capsulearena/client/ClientSetup.java"));
        assertTrue(client.contains("UnitMeshRenderer.applyObsModelFade(entity,start,target,delta,store,modelOwner,action,sourceFrame)"));
        String renderer=Files.readString(Path.of("src/main/java/dev/capsulearena/client/renderer/UnitMeshRenderer.java"));
        assertTrue(renderer.contains("opacityControl.consumeUnitProducer"));assertTrue(renderer.contains("opacityControl.advance(elapsed)"));
        assertTrue(renderer.indexOf("if (binding != null) dispatchObsAnimationEvents")<renderer.indexOf("MechVfx.publishModelOpacityWithFade"));
        assertFalse(renderer.contains("SourceStealthVisualRuntime.advanceAlpha("));
        assertTrue(renderer.contains("asset.getObsDataStore()!=store"));
    }
}
