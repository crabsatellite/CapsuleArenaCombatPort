package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import net.minecraft.world.entity.LivingEntity;
import dev.capsulearena.data.UnitDefinition;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Actual AttackFSM; real packaged ordinary weapon classification with a
 * supplied small model program. Not an original-runtime differential. */
class SourceOrdinaryRangePendingTest {
    private static WeaponSlot slot() throws Exception {
        var def=UnitDefinition.fromJson("10001",Files.readString(Path.of(
                ("content/original/assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/10001.json"))));
        var profile=def.getCombatWeapon(1).getSourceProfile();
        assertEquals(1,profile.attackStyleRaw());assertEquals(2,profile.rangeTypeRaw());
        return new WeaponSlot(WeaponType.RANGE,WeaponRank.C,1,20,10,30,1,
                Map.of("range_fire","2925"),WeaponHitType.BEAM_ENERGY,
                WeaponDeliveryKind.BEAM,SpecialAttackFamily.NONE,-1,profile);
    }
    private static final class Fixture {
        final AttackFSM fsm;
        final WeaponSlot one,two,special;
        int selected=1,entries,models,messages;
        boolean nativeContext=true;
        Fixture() throws Exception {
            one=slot();two=slot();
            special=new WeaponSlot(WeaponType.RANGE,WeaponRank.C,1,20,1,30,1,
                    Map.of("range_fire","2925"),WeaponHitType.BEAM_ENERGY,
                    WeaponDeliveryKind.SPECIAL_RANGED,SpecialAttackFamily.SPECIAL_RANGED,
                    -1,one.getSourceProfile());
            fsm=new AttackFSM(null,slot(),one,two,special,100,0,0,0,0);
            fsm.setRuntimeBridge(new AttackFSM.RuntimeBridge(){
                @Override public boolean sourceStepScheduling(){return true;}
                @Override public int selectedWeaponSlot(LivingEntity owner,int active){return selected;}
                @Override public AttackFSM.SourceActionContext resolveSourceActionContext(
                        LivingEntity owner,WeaponSlot weapon,AttackState state,int index,String token){
                    if(state!=AttackState.RANGE_ATTACK||!nativeContext)return null;
                    entries++;
                    var p=new SourceActionTiming.Profile("0209","atk02_stay","2925",
                            List.of(new SourceActionTiming.Control(2,0,12,1)));
                    return new AttackFSM.SourceActionContext("0209","atk02_stay","2925",100,-1,p);
                }
                @Override public void applyOwnerAxisMotion(LivingEntity owner,WeaponSlot weapon,
                        AttackState state,List<SourceActionTiming.Motion> motion,int target,int tick){models++;}
                @Override public void sourceAttackMessage(LivingEntity owner,WeaponSlot weapon,
                        AttackState state,int index,SourceActionTiming.Message message,int tick){messages++;}
            });
        }
        void step(int tick,int index){fsm.advanceSourceStep(tick,index,ignored->{});}
    }
    @Test void idleOnlyQueuesThenNextAttackEntersThenNextModelAdvances() throws Exception {
        var f=new Fixture();int ammo=f.one.getAmmoCurrent();f.fsm.tryAttack(1);
        f.step(40,0);
        assertEquals(AttackState.IDLE,f.fsm.getCurrentState(),"N must only queue +34");
        assertEquals(0,f.entries);assertEquals(0,f.models);assertEquals(0,f.messages);
        assertEquals(ammo,f.one.getAmmoCurrent());assertEquals(0,f.fsm.getCooldownTimer(1));
        f.step(40,1);
        assertEquals(AttackState.RANGE_ATTACK,f.fsm.getCurrentState());
        assertEquals(1,f.entries);assertEquals(0,f.models);assertEquals(0,f.messages);
        assertEquals(0,f.fsm.getOwnerAxisActionSourceUpdate());
        f.step(40,2);
        assertEquals(1,f.models);assertEquals(1,f.fsm.getOwnerAxisActionSourceUpdate());
    }
    @Test void pendingBoundaryIsASourceStepNotAWholeMinecraftTick() throws Exception {
        for(int requestStep=0;requestStep<3;requestStep++){
            var f=new Fixture();
            for(int step=0;step<requestStep;step++)f.step(50,step);
            f.fsm.tryAttack(1);f.step(50,requestStep);
            assertEquals(AttackState.IDLE,f.fsm.getCurrentState());
            int next=requestStep+1;f.step(50+next/3,next%3);
            assertEquals(AttackState.RANGE_ATTACK,f.fsm.getCurrentState());
            assertEquals(0,f.models);assertEquals(0,f.fsm.getOwnerAxisActionSourceUpdate());
            next++;f.step(50+next/3,next%3);
            assertEquals(1,f.models);assertEquals(1,f.fsm.getOwnerAxisActionSourceUpdate());
        }
    }
    @Test void descriptorUsesCurrentSelectionAtEntryNotAnInventedCapturedWeapon() throws Exception {
        var f=new Fixture();f.fsm.tryAttack(1);f.step(60,0);f.selected=2;f.step(60,1);
        // Admission arms no cooldown on either slot; Ranged's release does (0x68E680).
        assertEquals(2,f.fsm.getActiveSlot());assertEquals(0,f.fsm.getCooldownTimer(1));
        assertEquals(0,f.fsm.getCooldownTimer(2));assertEquals(1,f.entries);
    }
    @Test void changedPendingSelectionCannotSpendEmptyAmmoOrBypassSpecialAdmission() throws Exception {
        // Synthetic selection race through the real FSM. The recorded 2v2
        // crash is the actual-client failing-before evidence, not this fixture.
        for(int destination:List.of(2,3)){
            var f=new Fixture();int admittedAmmo=f.one.getAmmoCurrent();
            f.fsm.tryAttack(1);f.step(90,0);
            assertEquals(AttackState.IDLE,f.fsm.getCurrentState());
            if(destination==2)while(f.two.hasAmmo())f.two.consumeAmmo();
            f.selected=destination;f.nativeContext=false;
            int selectedAmmo=(destination==2?f.two:f.special).getAmmoCurrent();
            assertDoesNotThrow(()->f.step(90,1));
            assertEquals(AttackState.IDLE,f.fsm.getCurrentState());
            assertEquals(0,f.entries);assertEquals(0,f.models);assertEquals(0,f.messages);
            assertEquals(admittedAmmo,f.one.getAmmoCurrent());
            assertEquals(selectedAmmo,(destination==2?f.two:f.special).getAmmoCurrent());
            assertEquals(0,f.fsm.getCooldownTimer(destination));
            f.step(90,2);assertEquals(AttackState.IDLE,f.fsm.getCurrentState());
        }
    }
    @Test void forcedInterruptionAndRetirementCannotEnterAnOldPendingRange() throws Exception {
        var f=new Fixture();f.fsm.tryAttack(1);f.step(70,0);f.fsm.applyExternalStun(4);
        f.step(70,1);assertEquals(AttackState.STUNNED,f.fsm.getCurrentState());assertEquals(0,f.entries);
        var retired=new Fixture();retired.fsm.tryAttack(1);retired.step(80,0);retired.fsm.retireForReplacement();
        assertThrows(IllegalStateException.class,()->retired.step(80,1));assertEquals(0,retired.entries);
    }
}
