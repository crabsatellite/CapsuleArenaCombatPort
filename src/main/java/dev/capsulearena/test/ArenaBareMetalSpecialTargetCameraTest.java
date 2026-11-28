package dev.capsulearena.test;

import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaSpecialCameraController;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

/** Actual Camera.setup target-local cinematic path with a nonzero source look-at angle. */
public final class ArenaBareMetalSpecialTargetCameraTest {
    public static final String SCENARIO="runtime_input_special_target_camera";
    private static Stage stage=Stage.PREPARE;private static int stageTicks,failures;
    private static long sessionsBefore,lookAtBefore,nonzeroBefore,framesBefore,cleanupBefore,failuresBefore;
    private static ArenaSpecialCameraAdmissionTrace admissionTrace;
    private ArenaBareMetalSpecialTargetCameraTest() {}
    public static void resetForBatch(){stage=Stage.PREPARE;stageTicks=0;failures=0;admissionTrace=null;}
    public static Integer tick(){
        Minecraft mc=Minecraft.getInstance();if(mc.player==null||mc.level==null||mc.getSingleplayerServer()==null)return null;
        if(admissionTrace==null)admissionTrace=new ArenaSpecialCameraAdmissionTrace(SCENARIO);
        admissionTrace.observe();
        if(++stageTicks>500){fail("stage timed out "+stage);return finish();}
        if(stage==Stage.PREPARE){sessionsBefore=ArenaSpecialCameraController.targetLocalSessionStarts();lookAtBefore=ArenaSpecialCameraController.lookAtCalls();nonzeroBefore=ArenaSpecialCameraController.nonzeroLookAtCalls();framesBefore=ArenaSpecialCameraController.appliedFrames();cleanupBefore=ArenaSpecialCameraController.cleanupCount();failuresBefore=ArenaSpecialCameraController.runtimeFailureCount();PacketDistributor.sendToServer(new BareMetalCombatFixturePayload("10001","special_target_camera"));advance(Stage.WAIT_ACTIVE);return null;}
        UnitEntity ridden=current();UnitEntity remote=remote();
        if(stage==Stage.WAIT_ACTIVE){
            if(ridden==null||remote==null||remote.getSpecialPrimaryTargetId()!=ridden.getId())return null;
            if(ArenaSpecialCameraController.active()&&ArenaSpecialCameraController.targetLocal()
                    &&ArenaSpecialCameraController.sourceWeaponId()==43005
                    &&ArenaSpecialCameraController.targetLocalSessionStarts()>sessionsBefore
                    &&ArenaSpecialCameraController.lookAtCalls()>lookAtBefore
                    &&ArenaSpecialCameraController.nonzeroLookAtCalls()>nonzeroBefore
                    &&Math.abs(ArenaSpecialCameraController.lastLookAtYaw())>.1f
                    &&ArenaSpecialCameraController.appliedFrames()>framesBefore){
                CapsuleArena.LOGGER.info("[ArenaBareMetalSpecialTargetCameraTest] target camera actor={} rider={} yaw={} frames={} lookAtCalls={}",remote.getId(),ridden.getId(),ArenaSpecialCameraController.lastLookAtYaw(),ArenaSpecialCameraController.appliedFrames()-framesBefore,ArenaSpecialCameraController.lookAtCalls()-lookAtBefore);advance(Stage.WAIT_CLEANUP);
            }
            return null;
        }
        if(stage==Stage.WAIT_CLEANUP&&ridden!=null&&(remote==null||remote.getSyncedAttackFsmState()==AttackState.IDLE)
                &&!ArenaSpecialCameraController.active()){
            if(ArenaSpecialCameraController.cleanupCount()<=cleanupBefore)fail("target-local camera did not clean up");
            if(ArenaSpecialCameraController.runtimeFailureCount()!=failuresBefore)fail("target-local camera hit an unexpected VM failure");
            CapsuleArena.LOGGER.info("[ArenaBareMetalSpecialTargetCameraTest] PASS target-local SetAssailantLookAtRotate nonzero and cleanup");return finish();
        }
        return null;
    }
    private static UnitEntity current(){Minecraft mc=Minecraft.getInstance();return mc.player!=null&&mc.player.getVehicle() instanceof UnitEntity g?g:null;}
    private static UnitEntity remote(){Minecraft mc=Minecraft.getInstance();if(mc.level==null)return null;for(var entity:mc.level.entitiesForRendering())if(entity instanceof UnitEntity g&&"10002".equals(g.getUnitId())&&g!=current())return g;return null;}
    private static void advance(Stage next){stage=next;stageTicks=0;CapsuleArena.LOGGER.info("[ArenaBareMetalSpecialTargetCameraTest] stage={}",next);}
    private static void fail(String message){failures++;CapsuleArena.LOGGER.error("[ArenaBareMetalSpecialTargetCameraTest] {}",message);}
    private static int finish(){return failures+(admissionTrace==null?1:admissionTrace.finish());}
    private enum Stage{PREPARE,WAIT_ACTIVE,WAIT_CLEANUP}
}
