package dev.capsulearena.test;

import dev.capsulearena.content.ContentIdentity;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import dev.capsulearena.CapsuleArena;
import dev.capsulearena.client.camera.ArenaMouseInputController;
import dev.capsulearena.client.camera.SourceMouseProfile;
import dev.capsulearena.client.camera.SourceMouseTestAccess;
import dev.capsulearena.client.renderer.UnitMeshRenderer;
import dev.capsulearena.combat.AttackState;
import dev.capsulearena.combat.SourceUnitHurtState;
import dev.capsulearena.combat.SourceMapWeaponTiming;
import dev.capsulearena.entity.UnitEntity;
import dev.capsulearena.network.BareMetalCombatFixturePayload;

/** Actual key4/mouse/state/animation trace for source EAC/EB0 producer events. */
public final class ArenaBareMetalInputLifecycleTest {
    private static final String[] MAP_UNITS={"15001","10115","11127","12002","24794"};
    private static int stage,ticks,previousId=-1,failures;
    private static boolean mapCase,prepareRendered,comboRendered,disabledObserved,restoredObserved,damageObserved;
    private static final ClientStallObserver STALLS=new ClientStallObserver();
    /** Map cases repeated because the client froze during them. */
    private static int stallRepeats;
    private static final int STALL_REPEAT_LIMIT=3;
    private static int disableBefore,mapIndex,expectedGeneration,prepareDraws,comboDraws;
    private static SourceMapWeaponTiming.Profile mapProfile;
    private static int traceEntity=-1,traceEffect=-1,traceTicks,traceDrawTicks,traceLastSequence,traceUpdates;
    private static boolean traceDrawSeen;
    private static long traceGpuParticles;
    private ArenaBareMetalInputLifecycleTest() {}
    public static void resetForBatch() {
        stage=0;ticks=0;previousId=-1;failures=0;mapIndex=0;expectedGeneration=0;
        mapCase=false;prepareRendered=false;comboRendered=false;disabledObserved=false;restoredObserved=false;stallRepeats=0;
        damageObserved=false;disableBefore=0;prepareDraws=0;comboDraws=0;mapProfile=null;
        resetTrace();
    }
    public static Integer tick() {
        Minecraft mc=Minecraft.getInstance();if(mc.player==null||mc.level==null)return null;
        if(++ticks>400)return fail("timeout stage="+stage+" map="+mapCase);
        STALLS.observe(mc.level.getGameTime());
        try {
            return switch(stage) {
                case 0 -> prepare();
                case 1 -> waitForSource();
                case 2 -> fire();
                case 3 -> observeMiss();
                case 4 -> waitForMissRelease();
                case 5 -> observeMap();
                default -> finish();
            };
        }catch(Exception e){return fail(e.toString());}
    }
    private static Integer prepare() {
        var old=current();previousId=old==null?-1:old.getId();
        STALLS.reset(Minecraft.getInstance().level.getGameTime());
        ArenaMouseInputController.beginDeterministicTest(new SourceMouseProfile(10,50,false,false));
        prepareRendered=false;comboRendered=false;damageObserved=false;prepareDraws=0;comboDraws=0;mapProfile=null;
        resetTrace();
        var request=new BareMetalCombatFixturePayload(mapCase?MAP_UNITS[mapIndex]:"10002",
                mapCase?"special_map_weapon":"special_ranged_miss");
        expectedGeneration=request.generation();PacketDistributor.sendToServer(request);
        next(1);return null;
    }
    private static Integer waitForSource() {
        Minecraft mc=Minecraft.getInstance();var g=current();
        if(g==null||g.getId()==previousId||g.getTestFixtureGeneration()!=expectedGeneration
                ||!g.hasAppliedUnitDefinition()||g.getSourceSp()<30000||ticks<20)return null;
        if(mapCase) {
            if(!MAP_UNITS[mapIndex].equals(g.getUnitId()))return fail("wrong map fixture identity");
            mapProfile=SourceMapWeaponTiming.find(g.getUnitId(),g.getUnitDefinition().getCombatWeapon(3).getSourceWeaponId());
            if(mapProfile==null)return fail("current map fixture lacks attributed prepare/combo profile");
        }
        mc.player.setYRot(0);mc.player.setXRot(0);g.setYRot(0);g.setXRot(0);
        KeyMapping.click(mc.options.keyHotbarSlots[3].getKey());next(2);return null;
    }
    private static Integer fire() {
        var g=current();if(g==null||g.getWeaponSlot()!=3||ticks<20)return null;
        if(!g.isSourceCameraInputEnabled()||g.getSourceCameraInputScale()!=1)return fail("fresh source input state is not ready");
        disableBefore=g.getSourceCameraDisableSequence();ArenaRuntimeTests.pressPrimaryAttack();next(mapCase?5:3);return null;
    }
    private static void inject(int dx) {
        ((SourceMouseTestAccess)(Object)Minecraft.getInstance().mouseHandler).capsulearena$injectMouseMotion(dx,0,1.0f/60.0f);
    }
    private static Integer observeMiss() {
        var g=current();if(g==null||g.getSourceCameraDisableSequence()==disableBefore)return null;
        if(g.getSpecialAffectedTargetCount()!=0
                || g.getCurrentSourceUnitStatus()==SourceUnitHurtState.SPECIAL
                || g.getSpecialAttackPhase()==dev.capsulearena.combat.SpecialAttackPhase.CINEMATIC)
            return fail("zero-target miss incorrectly entered cinematic control");
        // Source disable and release may occur in one MC tick. Do not demand
        // the old, incorrect full cinematic duration of disabled input.
        if(!g.isSourceCameraInputEnabled()) {
            float yaw=Minecraft.getInstance().player.getYRot();inject(17);
            if(Minecraft.getInstance().player.getYRot()!=yaw || ArenaMouseInputController.rates().yawRate()!=0)return fail("disabled miss still accepted mouse turn");
        }
        disabledObserved=true;next(4);return null;
    }
    private static Integer waitForMissRelease() {
        var g=current();if(g==null||g.getSyncedAttackFsmState()!=AttackState.IDLE)return null;
        if(!g.isSourceCameraInputEnabled())return fail("special ranged release failed to enable input");
        inject(17);if(ArenaMouseInputController.rates().yawRate()==0)return fail("mouse did not recover after missed special release");
        restoredObserved=true;mapCase=true;next(0);return null;
    }
    private static Integer observeMap() {
        var g=current();if(g==null)return null;
        var animation=UnitMeshRenderer.lastRenderedAnimation(g.getId());
        if(animation!=null) {
            if(animation.getPath().equals((ContentIdentity.root()+"/animations/")+mapProfile.introAnimation()+".ani")){
                prepareRendered=true;prepareDraws++;
            }
            if(animation.getPath().equals((ContentIdentity.root()+"/animations/")+mapProfile.comboAnimation()+".ani")){
                comboRendered=true;comboDraws++;
            }
        }
        damageObserved|=g.getSpecialAffectedTargetCount()>0;
        if(g.getSpecialControlledTargetCount()!=0)return fail("map weapon inherited cinematic victim freeze");
        AttackState state=g.getSyncedAttackFsmState();
        if(g.getSourceMapTraceEntityId()>=0) {
            int current=g.getSourceMapTraceEntityId();
            if(traceEntity>=0&&traceEntity!=current)return fail("map carrier recreated while aiming");
            var e=Minecraft.getInstance().level.getEntity(current);
            if(e instanceof dev.capsulearena.entity.ArenaProjectileEntity trace) {
                traceEntity=current;traceTicks++;
                if(!trace.isSourceMapTrace())return fail("map is still using an ordinary trace");
                int effectId=trace.getClientMuzzleEffectId();
                if(effectId>=0) {
                    if(traceEffect>=0&&traceEffect!=effectId)return fail("map ZFX recreated while aiming");
                    traceEffect=effectId;
                    var effect=dev.capsulearena.vfx.ArenaEffectManager.getInstance().getEffect(effectId);
                    if(effect==null||effect.isStopped()||!effect.isSourceControllerPersistent()
                            ||trace.getClientMapTraceCreateCount()!=1)return fail("map effect lifetime is not owned by its carrier");
                    var scale=effect.getSourceAttachmentScale();
                    boolean drawn=trace.getClientMapTraceStart()!=null;
                    var drawnStart=drawn?trace.getClientMapTraceStart():trace.getSourceTraceStart();
                    var drawnEnd=drawn?trace.getClientMapTraceEnd():trace.getSourceTraceEnd();
                    double expected=drawnStart.distanceTo(drawnEnd)*40/90;
                    if(Math.abs(scale.x-5)>1e-5||Math.abs(scale.y-5)>1e-5||Math.abs(scale.z-expected)>1e-4)
                        return fail("map effect uses wrong native length/width scale: scale="+scale+" expectedZ="+expected
                                +" drawnStart="+drawnStart+" drawnEnd="+drawnEnd+" syncedStart="+trace.getSourceTraceStart());
                }
                if(trace.getSourceTraceSequence()!=traceLastSequence){traceUpdates++;traceLastSequence=trace.getSourceTraceSequence();}
            }
        }
        if(traceDrawSeen)traceDrawTicks++;traceDrawSeen=false;
        if(state==AttackState.SPECIAL_MAP_WEAPON_ATTACK && (!g.isSourceCameraInputEnabled()||g.getSourceCameraInputScale()!=1))
            return fail("prepare input state did not match native callback order");
        if(state==AttackState.SPECIAL_MAP_WEAPON_COMBO) {
            if(g.getSourceCameraInputScale()!=18)return fail("map combo lost its native scale18");
            if(g.getSourceMapAttackPointCount()==0 && !g.isSourceCameraInputEnabled()) {
                boolean pilotEnabled = g.isPilotCameraInputEnabled();
                float yaw = Minecraft.getInstance().player.getYRot();
                inject(17);
                boolean turned = Minecraft.getInstance().player.getYRot() != yaw;
                if (turned != pilotEnabled) return fail("map startup mouse input disagreed with the pilot camera gate");
            }
            if(g.getSourceMapAttackPointCount()>0) {
                if(!g.isSourceCameraInputEnabled())return fail("map first attack point did not enable input");
                inject(17);
                if(ArenaMouseInputController.rates().yawRate()==0)return fail("map active aim window ignored mouse input");
            }
        }
        if(state==AttackState.IDLE && g.getSourceMapAttackPointCount()>0) {
            if(STALLS.stalled()){
                if(++stallRepeats>STALL_REPEAT_LIMIT)return fail("the client froze during the map case in every attempt");
                CapsuleArena.LOGGER.info("[ArenaBareMetalInputLifecycleTest] map unit {} the client froze during the case; repeating it",g.getUnitId());
                next(0);return null;
            }
            if(traceTicks<80||traceDrawTicks<80||traceGpuParticles<=0||traceUpdates<40
                    ||traceEffect<0||g.getSourceMapTraceEntityId()!=-1
                    ||dev.capsulearena.vfx.ArenaEffectManager.getInstance().getEffect(traceEffect)!=null)
                return fail("map continuous GPU/aim/clear lifecycle incomplete ticks="+traceTicks+" drawTicks="+traceDrawTicks);
            if(!prepareRendered||!comboRendered||prepareDraws<10||comboDraws<20||!damageObserved
                    ||!g.hasSourceMapStopMessage()||g.getSourceMapAttackPointCount()!=mapProfile.attackPointFrames().size()
                    ||!g.isSourceCameraInputEnabled()||g.getSourceCameraInputScale()!=1
                    ||g.getSpecialSpConsumeSequence()!=1||g.getLastSpecialSpAfter()!=20000)
                return fail("map animation/message/input lifecycle incomplete unit="+g.getUnitId());
            if(g.getSourceMapDamagePulseCount()!=mapProfile.attackPointFrames().size()
                    ||g.getSourceMapDamageHitCount()<1||g.getSourceMapClearQueryCount()!=1)
                return fail("map fractional damage point/clear routing incomplete");
            if(g.getMapSpClearSequence()!=1||g.getMapSpClearBefore()!=20000
                    ||g.getMapSpClearAfter()!=0||g.getSourceSp()!=0)
                return fail("map literal clear failed to spend remaining20000 or incorrectly refilled caster SP");
            CapsuleArena.LOGGER.info("[Arena map client] unit={} passed=true key4=true intro={} combo={} "+
                            "prepareDrawTicks={} comboDrawTicks={} points={} stop=true damage=true inputRestored=true",
                    g.getUnitId(),mapProfile.introAnimation(),mapProfile.comboAnimation(),prepareDraws,comboDraws,
                    g.getSourceMapAttackPointCount());
            CapsuleArena.LOGGER.info("[Arena map damage client] unit={} pulses={} hits={} clearQueries={} ordinaryStatsBypassed=true",
                    g.getUnitId(),g.getSourceMapDamagePulseCount(),g.getSourceMapDamageHitCount(),g.getSourceMapClearQueryCount());
            CapsuleArena.LOGGER.info("[Arena map SP client] unit={} entryBefore=30000 entryAfter={} clearBefore={} clearAfter={} clearCount={} final={}",
                    g.getUnitId(),g.getLastSpecialSpAfter(),g.getMapSpClearBefore(),g.getMapSpClearAfter(),
                    g.getMapSpClearSequence(),g.getSourceSp());
            CapsuleArena.LOGGER.info("[Arena map trace client] unit={} carrierTicks={} drawableTicks={} gpuParticles={} aimUpdates={} created=1 cleared=true",
                    g.getUnitId(),traceTicks,traceDrawTicks,traceGpuParticles,traceUpdates);
            if(++mapIndex<MAP_UNITS.length){next(0);return null;}
            next(6);return finish();
        }
        return null;
    }
    private static UnitEntity current() {var p=Minecraft.getInstance().player;return p!=null&&p.getVehicle() instanceof UnitEntity g?g:null;}
    private static void resetTrace(){traceEntity=-1;traceEffect=-1;traceTicks=0;traceDrawTicks=0;
        traceLastSequence=0;traceUpdates=0;traceDrawSeen=false;traceGpuParticles=0;}
    public static void observeMapTraceSubmission(dev.capsulearena.vfx.ArenaEffect effect,int particles) {
        if(stage==5&&mapCase&&effect.entityId==traceEntity&&particles>0){traceDrawSeen=true;traceGpuParticles+=particles;}
    }
    private static void next(int value){stage=value;ticks=0;}
    private static Integer fail(String message){failures++;CapsuleArena.LOGGER.error("[ArenaBareMetalInputLifecycleTest] {}",message);return finish();}
    private static Integer finish(){
        ArenaMouseInputController.endDeterministicTest();
        if(failures==0&&(!disabledObserved||!restoredObserved||mapIndex!=MAP_UNITS.length))failures++;
        if(failures==0)CapsuleArena.LOGGER.info("[ArenaBareMetalInputLifecycleTest] PASS missed-special disable/restore=true mapCases={} source-prepare/combo/messages/slow-aim18/restore1=true",
                mapIndex);
        return failures;
    }
}
