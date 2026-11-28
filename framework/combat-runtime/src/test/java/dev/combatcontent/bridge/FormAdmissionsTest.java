package dev.combatcontent.bridge;

import dev.combatcontent.protocol.FormAdmission;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FormAdmissionsTest {
    @Test void predicatesUseExplicitBinary32HealthNamedPoolsAndReadOnlyConjunction(){
        var active=new FormAdmission.MagazineRef("scout","primary");var parked=new FormAdmission.MagazineRef("siege","secondary");
        var pools=new HashMap<FormAdmission.MagazineRef,FormAdmissions.Magazine>();pools.put(active,new FormAdmissions.Magazine(true,6,6));pools.put(parked,new FormAdmissions.Magazine(true,4,8));
        var facts=new FormAdmissions.Facts(){public FormAdmissions.Vitals vitals(){return new FormAdmissions.Vitals(Math.nextDown(50f),100);}public FormAdmissions.Magazine magazine(FormAdmission.MagazineRef resource){return pools.get(resource);}};
        var all=new FormAdmission(List.of(new FormAdmission.HealthPercentBelow(50),new FormAdmission.MagazineFull(active),new FormAdmission.MagazineAtLeast(parked,4)));
        var before=Map.copyOf(pools);assertTrue(FormAdmissions.allows(all,facts));assertEquals(before,pools);
        pools.put(parked,new FormAdmissions.Magazine(true,3,8));assertFalse(FormAdmissions.allows(all,facts));pools.put(parked,new FormAdmissions.Magazine(false,8,8));assertFalse(FormAdmissions.allows(all,facts));pools.remove(parked);assertFalse(FormAdmissions.allows(all,facts));
        assertFalse(FormAdmissions.allows(all,null));assertFalse(FormAdmissions.allows(new FormAdmission(List.of(new FormAdmission.Disabled())),null));assertTrue(FormAdmissions.allows(FormAdmission.unrestricted(),null));
        pools.put(active,new FormAdmissions.Magazine(true,0,0));assertTrue(FormAdmissions.allows(new FormAdmission(List.of(new FormAdmission.MagazineFull(active))),facts),"explicit zero-capacity equality is not an inferred infinite-ammo policy");
        assertThrows(IllegalArgumentException.class,()->new FormAdmissions.Vitals(1,0));assertThrows(IllegalArgumentException.class,()->new FormAdmissions.Magazine(true,2,1));
    }
}
