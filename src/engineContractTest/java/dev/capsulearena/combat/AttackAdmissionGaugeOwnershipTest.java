package dev.capsulearena.combat;

import java.util.ArrayList;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Attack admission is not a 671D40 Move/Jump call carrier. This does not
 * assert that every reachable native attack helper has been recovered. */
class AttackAdmissionGaugeOwnershipTest {
    private static WeaponSlot slot(WeaponType type) {
        return new WeaponSlot(type,WeaponRank.C,1,20,10,30,1,
                Map.of("range_fire","2925","melee_stay_1","7357"));
    }
    private static AttackFSM attack() {
        return new AttackFSM(null,slot(WeaponType.MELEE),slot(WeaponType.RANGE),
                slot(WeaponType.RANGE),slot(WeaponType.RANGE),100,0,0,0,1);
    }
    @Test void rangedKeyAdmissionDoesNotInventAMoveDashGaugeCall() {
        var fsm=attack();var debits=new ArrayList<Double>();fsm.setBoostDeductor(debits::add);
        int ammo=fsm.getWeaponSlot(1).getAmmoCurrent();
        fsm.tryAttack(1);fsm.tick(1);
        assertEquals(AttackState.RANGE_ATTACK,fsm.getCurrentState());
        assertTrue(debits.isEmpty(),"671D40 flag2 is Move dash entry, not RangeInit: "+debits);
        assertEquals(ammo-1,fsm.getWeaponSlot(1).getAmmoCurrent(),"keep the distinct ammo consumer");
    }
    @Test void meleeKeyAdmissionDoesNotInventAMoveContinuousGaugeCall() {
        var fsm=attack();var debits=new ArrayList<Double>();fsm.setBoostDeductor(debits::add);
        fsm.tryAttack(0);fsm.tick(1);
        assertEquals(AttackState.MELEE_ATTACK,fsm.getCurrentState());
        assertTrue(debits.isEmpty(),"671D40 flag1 is a Move update, not MeleeInit: "+debits);
    }
    @Test void compatibilityRapidRetriggerKeepsAmmoButDoesNotInventGaugeCalls() {
        var rapid=new WeaponSlot(WeaponType.RANGE,WeaponRank.C,1,20,10,1,1,
                Map.of("range_fire","2925"),WeaponHitType.PROJECTILE_PHYSICAL,
                WeaponDeliveryKind.RAPID_BALLISTIC);
        var fsm=new AttackFSM(null,slot(WeaponType.MELEE),rapid,slot(WeaponType.RANGE),
                slot(WeaponType.RANGE),100,0,0,0,1);
        var debits=new ArrayList<Double>();fsm.setBoostDeductor(debits::add);
        int ammo=rapid.getAmmoCurrent();
        for(int tick=1;tick<=12;tick++){fsm.tryAttack(1);fsm.tick(tick);}
        assertTrue(rapid.getAmmoCurrent()<ammo-1,"actually retrigger, not just repeat a rejected key");
        assertTrue(debits.isEmpty(),"a compatibility rapid shot is not a Move dash admission: "+debits);
    }
}
