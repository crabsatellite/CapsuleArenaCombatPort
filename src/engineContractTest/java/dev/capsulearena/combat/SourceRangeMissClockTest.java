package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import java.util.*;
import net.minecraft.world.entity.LivingEntity;
import dev.capsulearena.client.animation.SourceRangedAnimationDecision;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceRangeMissClockTest {
    @Test void rejectedPlayPreservesJumpWriterForZeroAndOnePolicies() {
        for(var policy:List.of(SourceRangedAnimationDecision.B39WriterPolicy.SET_ZERO,
                SourceRangedAnimationDecision.B39WriterPolicy.SET_ONE)) {
            for(String failure:List.of("missing-context","different-binding","unowned-stop-delay")) {
                var binding=SourceModelActionCatalog.packagedUnitModel(
                        failure.equals("unowned-stop-delay")?"2218":"0209")
                        .action(failure.equals("unowned-stop-delay")?"atk01_stay03":"atk02_stay");
                var decision=SourceRangedAnimationDecision.play(binding,
                        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),(ContentIdentity.root()+"/animations/")+binding.animation()+".ani"),2,policy);
                var ranged=slot();var fsm=new AttackFSM(null,slot(),ranged,slot(),slot(),100,0,0,0,0);
                boolean before=policy==SourceRangedAnimationDecision.B39WriterPolicy.SET_ZERO;
                fsm.writeSourceJumpLoopAllowed(before);int ammo=ranged.getAmmoCurrent();int[] factories={0};
                fsm.setRuntimeBridge(new AttackFSM.RuntimeBridge(){
                    @Override public boolean sourceStepScheduling(){return true;}
                    @Override public SourceRangedAnimationDecision resolveSourceRangedDecision(LivingEntity owner,WeaponSlot slot,int index){return decision;}
                    @Override public AttackFSM.SourceActionContext resolveSourceActionContext(LivingEntity owner,WeaponSlot slot,AttackState state,int index,String token){
                        return failure.equals("missing-context")?null:new AttackFSM.SourceActionContext(
                                failure.equals("different-binding")?SourceModelActionCatalog.packagedUnitModel("0209").action("atk02_jump"):binding,-1);
                    }
                    @Override public void spawnProjectile(LivingEntity owner,WeaponSlot slot,AttackState state,int index,int tick){factories[0]++;}
                });
                fsm.tryAttack(1);assertThrows(IllegalStateException.class,()->fsm.tick(1),failure+"/"+policy);
                assertEquals(before,fsm.sourceJumpLoopAllowed(),"failed PLAY must not commit B39: "+failure+"/"+policy);
                assertEquals(ammo,ranged.getAmmoCurrent());assertEquals(0,factories[0]);
            }
        }
    }
    @Test void commandTwoAloneIsNotSingleCacheOwnership() {
        var route=dev.capsulearena.client.animation.SourceAnimationSlotRouting.resolve(2,true,true,false,false);
        assertEquals(2,route.modelPart());
        assertFalse(route.clearOverlay());
        assertFalse(slot().supportsSelectedActionDelay("range_fire",2),
                "command2 can retain a distinct overlay; a command number cannot authorize STOPDELAY");
    }
    @Test void exactSource17026DelayStillRequiresLiveRawAndCanonicalBinding() throws Exception {
        var definition=dev.capsulearena.data.UnitDefinition.fromJson("17026",java.nio.file.Files.readString(
                java.nio.file.Path.of(("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/17026.json"))));
        var weapon=definition.getCombatWeapon(2);
        var decision=dev.capsulearena.client.animation.SourceRangedAnimationSelection.decideOrdinary(
                definition,weapon,dev.capsulearena.movement.MovementState.WAIT,0,0,0,
                SourceRangedAnimationDecision.D8cContact.UNKNOWN);
        assertEquals(SourceRangedAnimationDecision.Disposition.PLAY,decision.disposition());
        assertEquals(2,decision.commandType());
        String animation=decision.animation().getPath().replace((ContentIdentity.root()+"/animations/"),"").replace(".ani","");
        var profile=decision.binding().profile();
        assertNotNull(profile);assertTrue(profile.hasStopDelays());
        int frames=SourceActionControlRegistry.inclusiveAnimationFrames(animation);
        var ranged=new WeaponSlot(WeaponType.RANGE,WeaponRank.C,1,20,10,30,1,
                Map.of("range_fire",animation),WeaponHitType.MELEE_PHYSICAL,
                WeaponDeliveryKind.THROWN_MELEE,SpecialAttackFamily.NONE,-1,weapon.getSourceProfile());
        assertFalse(ranged.supportsSelectedActionDelay("range_fire",2));
        assertFalse(ranged.supportsSelectedActionDelay("range_fire",3));
        assertFalse(ranged.supportsSelectedActionDelay("range_fire",1));
        assertFalse(ranged.supportsSelectedActionDelay("sp_ranged_combo",2));
        var fsm=new AttackFSM(null,slot(),ranged,slot(),slot(),100,0,0,0,0);
        var messages=new ArrayList<SourceActionTiming.Message>();
        fsm.setRuntimeBridge(new AttackFSM.RuntimeBridge(){
            @Override public boolean sourceStepScheduling(){return true;}
            @Override public SourceRangedAnimationDecision resolveSourceRangedDecision(LivingEntity owner,WeaponSlot slot,int index){return decision;}
            @Override public AttackFSM.SourceActionContext resolveSourceActionContext(LivingEntity owner,WeaponSlot slot,AttackState state,int index,String token){
                return state==AttackState.RANGE_ATTACK?new AttackFSM.SourceActionContext(decision.binding(),-1):null;
            }
            @Override public void sourceAttackMessage(LivingEntity owner,WeaponSlot slot,AttackState state,int index,SourceActionTiming.Message message,int tick){messages.add(message);}
        });
        var expected=SourceActionTiming.resolve(profile,frames,1,true);
        assertNotNull(expected);assertFalse(expected.delayedFrames().isEmpty());
        int ammo=ranged.getAmmoCurrent();fsm.tryAttack(1);
        assertThrows(IllegalStateException.class,()->fsm.tick(0));
        assertEquals(ammo,ranged.getAmmoCurrent());assertTrue(messages.isEmpty());
        assertNull(fsm.getActiveSourceActionTiming(),"standalone clock math is not a live-slot admission");
    }
    @Test void forgedSelectedProfileWithoutItsBindingCannotFallBackToCompatibilityTiming() {
        var ranged=slot();var fsm=new AttackFSM(null,slot(),ranged,slot(),slot(),100,0,0,0,0);
        int[] factories={0};var profile=new SourceActionTiming.Profile("0209","atk02_stay","2925",
                List.of(new SourceActionTiming.Control(0,0,18,3),new SourceActionTiming.Control(1,1,12,1)));
        fsm.setRuntimeBridge(new AttackFSM.RuntimeBridge(){
            @Override public boolean sourceStepScheduling(){return true;}
            @Override public SourceRangedAnimationDecision resolveSourceRangedDecision(LivingEntity owner,WeaponSlot slot,int index){
                return SourceRangedAnimationDecision.play(SourceModelActionCatalog.packagedUnitModel("0209").action(profile.action()),
                        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),(ContentIdentity.root()+"/animations/2925.ani")),
                        2,SourceRangedAnimationDecision.B39WriterPolicy.SET_ZERO);
            }
            @Override public AttackFSM.SourceActionContext resolveSourceActionContext(LivingEntity owner,WeaponSlot slot,AttackState state,int index,String token){
                return new AttackFSM.SourceActionContext(profile.model(),profile.action(),profile.animation(),16,-1,profile);
            }
            @Override public void spawnProjectile(LivingEntity owner,WeaponSlot slot,AttackState state,int index,int tick){factories[0]++;}
        });
        int ammo=ranged.getAmmoCurrent();fsm.tryAttack(1);
        assertThrows(IllegalStateException.class,()->fsm.tick(0));
        assertEquals(ammo,ranged.getAmmoCurrent());assertEquals(0,factories[0]);
    }
    private static WeaponSlot slot(){return new WeaponSlot(WeaponType.RANGE,WeaponRank.C,1,20,10,30,1,Map.of("range_fire","2925"));}
    @Test void presentEmptyProgramDoesNotBorrowCompatibilityAmmoOrFactory(){
        var ranged=slot();var fsm=new AttackFSM(null,slot(),ranged,slot(),slot(),100,1,1,1,0);
        // Real packaged no-control action, supplied through the test bridge;
        // this is not a claim that RangeInit naturally selects this action.
        var binding=SourceModelActionCatalog.packagedUnitModel("0209").bindings().stream()
                .filter(b->b.profile()!=null&&b.profile().controls().isEmpty()).findFirst().orElseThrow();
        int[] factories={0};
        fsm.setRuntimeBridge(new AttackFSM.RuntimeBridge(){
            @Override public boolean sourceStepScheduling(){return true;}
            @Override public SourceRangedAnimationDecision resolveSourceRangedDecision(LivingEntity owner,WeaponSlot slot,int index){
                return SourceRangedAnimationDecision.play(binding,
                        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ContentIdentity.namespace(),(ContentIdentity.root()+"/animations/")+binding.animation()+".ani"),
                        2,SourceRangedAnimationDecision.B39WriterPolicy.SET_ZERO);
            }
            @Override public AttackFSM.SourceActionContext resolveSourceActionContext(LivingEntity owner,WeaponSlot slot,AttackState state,int index,String token){
                return state==AttackState.RANGE_ATTACK?new AttackFSM.SourceActionContext(binding,-1):null;
            }
            @Override public void spawnProjectile(LivingEntity owner,WeaponSlot slot,AttackState state,int index,int tick){factories[0]++;}
        });
        int ammo=ranged.getAmmoCurrent();fsm.tryAttack(1);fsm.tick(1);
        assertTrue(fsm.usesSourcePrimaryMessages());assertFalse(fsm.sourceRangeWithoutHandle());
        assertEquals(0,fsm.getCooldownTimer(1),"admission arms no cooldown; Ranged's release does (0x68E680)");
        int releaseCooldown=-1;
        for(int tick=2;tick<20;tick++){
            fsm.tick(tick);
            if(releaseCooldown<0&&fsm.getCurrentState()==AttackState.IDLE)releaseCooldown=fsm.getCooldownTimer(1);
        }
        assertEquals(ranged.cooldownTicks,releaseCooldown,"Ranged's release arms the whole cooldown");
        assertEquals(AttackState.IDLE,fsm.getCurrentState());assertEquals(ammo,ranged.getAmmoCurrent());
        assertEquals(0,factories[0]);
    }
    @Test void literalMissAndUnsupportedContactHaveNoAmmoFactoryClockOrTimeout(){
        for(var decision:List.of(SourceRangedAnimationDecision.lookupMiss("absent",2,
                SourceRangedAnimationDecision.B39WriterPolicy.SET_ZERO),SourceRangedAnimationDecision.unsupportedD8c())){
            var ranged=slot();var fsm=new AttackFSM(null,slot(),ranged,slot(),slot(),100,1,1,1,0);
            int[] factories={0};fsm.setRuntimeBridge(new AttackFSM.RuntimeBridge(){
                @Override public boolean sourceStepScheduling(){return true;}
                @Override public SourceRangedAnimationDecision resolveSourceRangedDecision(LivingEntity owner,WeaponSlot slot,int index){return decision;}
                @Override public void spawnProjectile(LivingEntity owner,WeaponSlot slot,AttackState state,int index,int tick){factories[0]++;}
            });
            int ammo=ranged.getAmmoCurrent();fsm.tryAttack(1);fsm.tick(1);
            assertTrue(fsm.sourceRangeWithoutHandle());assertEquals(0,fsm.getAttackTimer());
            assertEquals(0,fsm.getCooldownTimer(1),"admission arms no cooldown; Ranged's release does (0x68E680)");
            assertNull(fsm.getActiveAnimationId());assertFalse(fsm.usesSourcePrimaryMessages());
            for(int tick=2;tick<100;tick++){fsm.tryAttack(1);fsm.tick(tick);}
            assertEquals(AttackState.RANGE_ATTACK,fsm.getCurrentState());assertEquals(ammo,ranged.getAmmoCurrent());
            assertEquals(0,factories[0]);assertEquals(-1,fsm.getOwnerAxisActionSourceUpdate(),"no raw clock uses the existing unavailable sentinel");
            fsm.applyExternalStun(4);assertEquals(AttackState.STUNNED,fsm.getCurrentState());
            assertFalse(fsm.sourceRangeWithoutHandle());
            assertEquals(ranged.cooldownTicks,fsm.getCooldownTimer(1),"leaving the handle-less Ranged action is its release");
        }
    }
}
