package dev.capsulearena.combat;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;

class SourceRangedMultiRuntimeTest {
    @Test void gmcannonPierceHasLiteralWidthAndScaleAndNoConfirmation() {
        var p=SourceRangedMultiRuntime.require(40174);assertEquals(50,p.widthRaw());assertEquals(1,p.pierce());
        assertFalse(SourceRangedMultiRuntime.finalConfirmationSoundAllowed());
        var volume=SourceRangedMultiRuntime.volume(p,Vec3.ZERO,new Vec3(0,0,20));
        assertTrue(volume.intersectsSphere(new Vec3(.8,0,10),.3));
        assertFalse(volume.intersectsSphere(new Vec3(5,0,10),.3));
    }
    @Test void nearestUnitOnlyIsDistinctFromOrderedPiercingList() {
        var a=new SourceRangedMultiRuntime.Candidate(4,20);var b=new SourceRangedMultiRuntime.Candidate(5,8);
        assertEquals(List.of(5),SourceRangedMultiRuntime.select(List.of(a,b),false));
        assertEquals(List.of(5,4),SourceRangedMultiRuntime.select(List.of(a,b),true));
        assertEquals(12,SourceRangedMultiRuntime.select(java.util.stream.IntStream.range(0,20)
                .mapToObj(i->new SourceRangedMultiRuntime.Candidate(i,i)).toList(),true).size());
    }
    @Test void underOneHundredSourceUnitsUsesFullCameraFarPoint() {
        assertEquals(new Vec3(0,0,150),SourceRangedMultiRuntime.cameraPoint(Vec3.ZERO,new Vec3(0,0,2.49),Vec3.ZERO,new Vec3(0,0,1),150));
        assertEquals(new Vec3(0,0,2.5),SourceRangedMultiRuntime.cameraPoint(Vec3.ZERO,new Vec3(0,0,2.5),Vec3.ZERO,new Vec3(0,0,1),150));
    }
    @Test void literalProgramsOwnAllMultiFactoriesAndNeverUseFangSink() {
        assertEquals(92,SourceRangedScriptPrograms.all().values().stream().filter(SourceRangedScriptPrograms.Program::multiFactoryOnly).count());
        var scene=SourceRangedScriptSessionTest.SCENE;var plan=new SourceRangedScriptSession().invoke("GMCannon2RangedAttack",scene);
        assertEquals(List.of("cannon01","cannon02"),plan.requests().stream().map(SourceRangedScriptSession.FactoryRequest::node).toList());
        assertEquals(2,plan.requests().size());
        assertTrue(plan.requests().stream().allMatch(r->r.api().equals("RangedMultiAttackProc")));
    }
    @Test void directWeaponFieldsBuildVolumeProfileAndHalveScopedBeamWidth() {
        var direct = SourceRangedMultiRuntime.fromWeaponFields(45049, 65.0f, 65.0f, 1, 20, 1.0f, "fx/pierce_impact");
        assertEquals(65.0f, direct.widthRaw());
        assertEquals(65.0f, direct.heightRaw());
        assertEquals(1, direct.pierce());
        assertEquals(20, direct.pierceRate());
        var normalVolume = SourceRangedMultiRuntime.volume(direct, Vec3.ZERO, new Vec3(0, 0, 20), false);
        var scopedVolume = SourceRangedMultiRuntime.volume(direct, Vec3.ZERO, new Vec3(0, 0, 20), true);
        assertTrue(normalVolume.intersectsSphere(new Vec3(0.7, 0, 10), 0.1));
        assertFalse(scopedVolume.intersectsSphere(new Vec3(0.7, 0, 10), 0.1));
        assertTrue(scopedVolume.intersectsSphere(new Vec3(0.3, 0, 10), 0.1));
    }
}
