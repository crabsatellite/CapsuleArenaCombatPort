package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceAttackMemberPolicyTest {
    @Test void messageEightAlternatesInsideEveryPointNotAcrossSourcePoints() {
        for(int point=0;point<10;point++)
            for(int member=0;member<4;member++)
                assertEquals((member&1)!=0,SourceAttackMemberPolicy.secondary(8,member,false));
    }
    @Test void positiveSpeedUsesTheSameMovingFactoryRegardlessOfSevenEightFlags() {
        for(int mode:new int[]{1,7,8})for(int member=0;member<19;member++) {
            assertFalse(SourceAttackMemberPolicy.secondary(mode,member,true));
            if(mode==7)assertTrue(SourceAttackMemberPolicy.secondary(mode,member,false));
            if(mode==1)assertFalse(SourceAttackMemberPolicy.secondary(mode,member,false));
        }
        assertThrows(IllegalArgumentException.class,()->SourceAttackMemberPolicy.secondary(2,0,false));
    }
    private SourceWeaponMemberSnapshot member(int index,String name,double x) {
        return new SourceWeaponMemberSnapshot(index,name,new SourceHardpointSnapshot(12,"17020",1,-1,x,1,0));
    }
    @Test void packetMemberIdentityCannotBorrowAAnotherBarrelFormSlotOrDuplicateOrdinal() {
        var nodes=List.of("machinegun01","machinegun02","machinegun03","machinegun04");
        assertTrue(SourceWeaponMemberSnapshot.validBatch(List.of(member(0,nodes.get(0),-.5),member(3,nodes.get(3),.5)),12,"17020",1,-1,nodes));
        assertFalse(SourceWeaponMemberSnapshot.validBatch(List.of(member(0,nodes.get(1),-.5)),12,"17020",1,-1,nodes));
        assertFalse(SourceWeaponMemberSnapshot.validBatch(List.of(member(0,nodes.get(0),0),member(0,nodes.get(0),1)),12,"17020",1,-1,nodes));
        assertFalse(SourceWeaponMemberSnapshot.validBatch(List.of(member(0,nodes.get(0),0)),12,"17021",1,-1,nodes));
        assertFalse(SourceWeaponMemberSnapshot.validBatch(List.of(member(0,nodes.get(0),0)),12,"17020",2,-1,nodes));
        assertFalse(SourceWeaponMemberSnapshot.validBatch(List.of(member(0,nodes.get(0),Double.NaN)),12,"17020",1,-1,nodes));
    }
}
