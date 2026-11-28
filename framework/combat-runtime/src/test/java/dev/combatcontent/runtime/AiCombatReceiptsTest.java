package dev.combatcontent.runtime;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class AiCombatReceiptsTest {
    @Test void onlyActualDistinctPrimaryReceiptsAdvanceAndNewLivesCannotReuseContacts(){
        var receipts=new AiCombatReceipts();receipts.life(1);
        assertEquals(0,receipts.snapshot(500).shots());
        receipts.primary("controller-1:action-7:event-1",500,2);
        receipts.primary("controller-1:action-7:event-1",501,2);
        receipts.primary("controller-1:action-7:event-2",516,2);
        receipts.contact(new AiCombatReceipts.Contact(2,UUID.randomUUID(),7,1,516));
        assertEquals(2,receipts.snapshot(600).shots());assertEquals(7,receipts.snapshot(600).contact().action());
        receipts.life(2);assertEquals(0,receipts.snapshot(600).shots());assertNull(receipts.snapshot(600).contact());
    }
    @Test void incomingThreatsExpireAndRetainSeparateAttackerIdentities(){
        var receipts=new AiCombatReceipts();receipts.life(1);var id=UUID.randomUUID();
        receipts.incoming(new AiCombatReceipts.Incoming(3,id,new DefensiveAiTactics.Vector(1,0,0),true,1,true,0));
        receipts.incoming(new AiCombatReceipts.Incoming(3,id,new DefensiveAiTactics.Vector(2,0,0),true,1,true,500));
        assertEquals(1,receipts.snapshot(1500).incoming().size());assertTrue(receipts.snapshot(1501).incoming().isEmpty());
    }
    @Test void hurtReadsConsumeOnlyTheLatchAndDamageReadsKeepTheSignedThreshold(){
        var receipts=new AiCombatReceipts();
        receipts.life(1);
        receipts.damagePacket(420);
        receipts.damagePacket(80);
        assertTrue(receipts.checkHurt(false));
        assertFalse(receipts.checkHurt(false));
        assertTrue(receipts.accumulatedDamageExceeds(499));
        assertFalse(receipts.accumulatedDamageExceeds(500));
        receipts.damagePacket(0);
        receipts.resetAccumulatedDamage();
        assertTrue(receipts.checkHurt(false));
        assertFalse(receipts.accumulatedDamageExceeds(0));
        assertTrue(receipts.checkHurt(true));
        assertTrue(receipts.checkHurt(true));
        assertFalse(receipts.checkHurt(false));
        receipts.damagePacket(Integer.MAX_VALUE);
        receipts.damagePacket(1);
        assertFalse(receipts.accumulatedDamageExceeds(-1));
        receipts.life(2);
        assertTrue(receipts.accumulatedDamageExceeds(-1));
        assertFalse(receipts.checkHurt(false));
    }
}
