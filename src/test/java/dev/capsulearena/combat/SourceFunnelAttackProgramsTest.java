package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;
import java.util.List;
import dev.capsulearena.combat.SourceRangedScriptSession.*;
import static org.junit.jupiter.api.Assertions.*;

final class SourceFunnelAttackProgramsTest {
    private static final Vector POS=new Vector(110,220,330),R=new Vector(1,0,0),U=new Vector(0,1,0),F=new Vector(0,0,1);
    private static final Orientation SCENE=new Orientation(POS,R,U,F);
    private static final Ray RAY=new Ray(POS,F);
    @Test void defaultWrapperProducesExactlyOneDirectSinkNotAnInventedScript() {
        var p=SourceFunnelAttackPrograms.compile(SourceFunnelActorProfile.forWeapon(42072),RAY,SCENE);
        assertEquals("",p.function());assertEquals(0,p.executedInstructions());assertEquals(1,p.rays().size());
        assertEquals(new FactoryRequest(-1,"RangedAttackProc","FUNNEL",RAY),p.rays().getFirst());
        assertEquals(p,SourceFunnelAttackPrograms.compile(SourceFunnelActorProfile.forWeapon(42072),RAY,null));
    }
    @Test void actualUnit11018PrototypeEmitsFiveIndependentRaysInLiteralNodeOrder() {
        for(int weapon:new int[]{42057,42060}) {
            var p=SourceFunnelAttackPrograms.compile(SourceFunnelActorProfile.forWeapon(weapon),RAY,SCENE);
            assertEquals(List.of("FUNNEL_03","FUNNEL_01","FUNNEL_02","FUNNEL_04","FUNNEL_05"),p.rays().stream().map(FactoryRequest::node).toList());
            assertOffsets(p,List.of(0f,-.04f,-.02f,.02f,.04f));
        }
    }
    @Test void actualUnit11087PrototypeKeepsItsFourCallsIncludingTheRepeatedCentreNode() {
        var p=SourceFunnelAttackPrograms.compile(SourceFunnelActorProfile.forWeapon(28397),RAY,SCENE);
        assertEquals(List.of("FUNNEL_2","FUNNEL_1","FUNNEL_2","FUNNEL_3"),p.rays().stream().map(FactoryRequest::node).toList());
        assertOffsets(p,List.of(0f,-.04f,-.02f,.02f));
    }
    @Test void customPathCannotBorrowActorAxesWhenCreatorAimIsMissing() {
        assertThrows(IllegalArgumentException.class,()->SourceFunnelAttackPrograms.compile(SourceFunnelActorProfile.forWeapon(42057),RAY,null));
        var orthogonalCreator=new Orientation(POS,new Vector(0,1,0),new Vector(1,0,0),F);
        var p=SourceFunnelAttackPrograms.compile(SourceFunnelActorProfile.forWeapon(42057),RAY,orthogonalCreator);
        assertEquals(0,p.rays().get(1).ray().direction().x(),0);
        assertTrue(p.rays().get(1).ray().direction().y()<0,"spread follows supplied original creator right, not actor forward-derived right");
    }
    private static void assertOffsets(SourceFunnelAttackPrograms.Plan plan,List<Float> offsets) {
        assertEquals(offsets.size(),plan.rays().size());assertTrue(plan.executedInstructions()>0);
        for(int i=0;i<offsets.size();i++) {
            var r=plan.rays().get(i);assertEquals(POS,r.ray().position());
            double length=Math.sqrt(1.0+offsets.get(i)*offsets.get(i));
            assertEquals(offsets.get(i)/length,r.ray().direction().x(),1e-7);
            assertEquals(0,r.ray().direction().y(),0);assertEquals(1/length,r.ray().direction().z(),1e-7);
            assertTrue(r.pc()>=0);assertEquals("RangedAttackProc",r.api());
        }
    }
}
