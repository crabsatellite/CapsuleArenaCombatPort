package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import dev.capsulearena.testsupport.OriginalNames;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;
import dev.capsulearena.combat.SourceRangedScriptSession.*;

class SourceRangedScriptSceneAdapterTest {
    @Test void reflectedCrossAndNativeTwentyUnitTranslationNeverBecomeTwentyDegrees() {
        double scale=dev.capsulearena.movement.ArenaMovementSpatialAdapter.SOURCE_WORLD_UNITS_PER_MINECRAFT_BLOCK;
        Vec3 offset=new Vec3(3,4,-5),forward=new Vec3(0,0,1);
        var orientation=SourceRangedScriptSceneAdapter.orientation(offset,forward,scale);
        Scene scene=new Scene() {
            public Orientation camera(){return orientation;}public Orientation actorAim(){return orientation;}
            public Ray attackRay(){return null;}public Vector nodePosition(String n){return null;}
            public Vector nodeDirection(String n){return null;}
        };
        var rays=new SourceRangedScriptSession().invoke(OriginalNames.rangedScriptFunction(10007,40018),scene).requests();
        for(int i=0;i<2;i++) {
            var point=SourceRangedScriptSceneAdapter.point(rays.get(i).ray().position(),scale);
            assertEquals(offset.x()+(i==0?20:-20)/scale,point.x(),1e-5);
            assertEquals(offset.y(),point.y(),1e-5);assertEquals(offset.z(),point.z(),1e-5);
            assertEquals(forward,SourceRangedScriptSceneAdapter.direction(rays.get(i).ray().direction()));
        }
    }
    @Test void all145OrdinaryDeclaredBanksFitTransportWithoutSamplingUnusedGdtNames() throws Exception {
        int ordinary=0,max=0;
        for(var slot:SourceRangedScriptPrograms.slots()) {
            var program=SourceRangedScriptPrograms.get(slot.function());if(!program.directFactoryOnly())continue;
            String path=("assets/"+ContentIdentity.namespace()+"/"+ContentIdentity.root()+"/units/")+slot.unit()+".json";
            try(var stream=getClass().getClassLoader().getResourceAsStream(path)) {
                var definition=com.google.gson.JsonParser.parseString(new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
                var weapon=definition.getAsJsonObject("combat").getAsJsonObject("weaponSlots").getAsJsonObject(Integer.toString(slot.slot()));
                if(weapon.get("sourceDeliveryKind").getAsString().equals("funnel"))continue;
                assertEquals(slot.function(),weapon.getAsJsonObject("sourceRuntimeFields").get("rangedScriptFunction").getAsString());
                var names=program.namedNodes();assertFalse(names.isEmpty());
                assertTrue(names.size()<=SourceWeaponMemberSnapshot.MAX_MEMBERS);max=Math.max(max,names.size());ordinary++;
            }
        }
        assertEquals(145,ordinary);assertEquals(34,max);
    }
    @Test void sourceCoordinateRoundTripUsesTheSameReflectionAndSingleIsotropicScale() {
        Vec3 relative=new Vec3(-1.25,2.5,3.75);double scale=200;
        assertEquals(relative,SourceRangedScriptSceneAdapter.point(SourceRangedScriptSceneAdapter.point(relative,scale),scale));
        assertThrows(IllegalArgumentException.class,()->SourceRangedScriptSceneAdapter.point(relative,0));
    }
    @Test void completeCameraCopyPreservesRolledAndExactlyVerticalFiringPlanes() {
        double scale=40;Vec3 origin=new Vec3(3,4,-5);
        for(var forward:new Vec3[]{new Vec3(0,0,1),new Vec3(0,1,0),new Vec3(0,-1,0)}) {
            var baseRight=new Vec3(-1,0,0);var baseUp=baseRight.cross(forward);
            for(int degree=0;degree<360;degree+=15) {
                double a=Math.toRadians(degree);var right=baseRight.scale(Math.cos(a)).add(baseUp.scale(Math.sin(a)));
                var up=baseUp.scale(Math.cos(a)).subtract(baseRight.scale(Math.sin(a)));
                var copied=SourceRangedScriptSceneAdapter.orientation(origin,right,up,forward,scale);
                Scene scene=new Scene(){
                    public Orientation camera(){return copied;}public Orientation actorAim(){return copied;}
                    public Ray attackRay(){return null;}public Vector nodePosition(String n){return null;}
                    public Vector nodeDirection(String n){return null;}
                };
                var plan=new SourceRangedScriptSession().invoke(OriginalNames.rangedScriptFunction(10007,40018),scene);
                assertEquals(2,plan.requests().size());
                for(int i=0;i<2;i++) {
                    // Original first Right(-20), second Right(+20), fresh copies.
                    var expected=origin.add(right.scale((i==0?-20:20)/scale));
                    var actual=SourceRangedScriptSceneAdapter.point(plan.requests().get(i).ray().position(),scale);
                    assertEquals(expected.x(),actual.x(),1e-6);assertEquals(expected.y(),actual.y(),1e-6);assertEquals(expected.z(),actual.z(),1e-6);
                    assertEquals(forward,SourceRangedScriptSceneAdapter.direction(plan.requests().get(i).ray().direction()));
                }
            }
        }
    }
    @Test void missingMalformedOrWrongHandedCameraIsRefusedNotReconstructed() {
        Vec3 origin=new Vec3(0,0,0),forward=new Vec3(0,0,1),right=new Vec3(-1,0,0),up=new Vec3(0,1,0);
        assertThrows(SourceRangedScriptSceneAdapter.OrientationUnavailableException.class,()->SourceRangedScriptSceneAdapter.orientation(origin,null,up,forward,40));
        assertThrows(SourceRangedScriptSceneAdapter.OrientationUnavailableException.class,()->SourceRangedScriptSceneAdapter.orientation(origin,right,forward,forward,40));
        assertThrows(SourceRangedScriptSceneAdapter.OrientationUnavailableException.class,()->SourceRangedScriptSceneAdapter.orientation(origin,right.scale(-1),up,forward,40));
        assertThrows(SourceRangedScriptSceneAdapter.OrientationUnavailableException.class,()->SourceRangedScriptSceneAdapter.orientation(new Vec3(Double.NaN,0,0),right,up,forward,40));
        assertThrows(SourceRangedScriptSceneAdapter.OrientationUnavailableException.class,()->SourceRangedScriptSceneAdapter.orientation(origin,new Vec3(0,1,0),40));
    }
}
