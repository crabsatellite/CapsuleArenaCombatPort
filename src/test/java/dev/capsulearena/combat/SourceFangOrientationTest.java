package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import dev.capsulearena.combat.SourceRangedAimRuntime.Vec3;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class SourceFangOrientationTest {
    private static final float[][] FORWARD={{0,0,1},{.6f,0,.8f},{.3f,.4f,.8660254f},{-.5f,.70710677f,.5f},{0,1,0},{0,0,-1}};
    private static final float[][] UP={{.3f,1,.2f},{0,1,0},{-.4f,.8f,.2f},{.6f,.7f,-.1f},{1,0,0},{0,1,0}};
    private static Vec3 reflected(float[] v){return new Vec3(-v[0],v[1],v[2]);}
    private static float raw(String hex){return Float.intBitsToFloat((int)Long.parseUnsignedLong(hex,16));}
    private static void vector(Vec3 actual,Vec3 expected){assertEquals(expected.x(),actual.x(),2E-6);assertEquals(expected.y(),actual.y(),2E-6);assertEquals(expected.z(),actual.z(),2E-6);}
    private static List<String> nativeRows() throws Exception {
        var path=Path.of(("build/native/"+ContentIdentity.researchPrefix()+"fang-basis.stdout.csv"));assertTrue(Files.isRegularFile(path),"run authenticated POD basis probe first");
        var rows=Files.readAllLines(path);assertEquals("complete,rows=108",rows.getLast());return rows;
    }
    @Test void storedBasisAndWorldAxisRollMatchFortyEightActualNativeMathRows() throws Exception {
        int count=0;
        for(var line:nativeRows())if(line.startsWith("basis,")) {
            var r=line.split(",");int input=Integer.parseInt(r[2]),roll=Integer.parseInt(r[3]);
            float radians=roll*.3490658503988659f;
            var actual=SourceFangOrientation.rolled(new SourceFangOrientation.Basis(reflected(FORWARD[input]),reflected(UP[input])),radians);
            vector(actual.forward(),new Vec3(-raw(r[4]),raw(r[5]),raw(r[6])));
            vector(actual.secondary(),new Vec3(-raw(r[7]),raw(r[8]),raw(r[9])));
            // Independently multiply the original row-vector extra-Y matrix
            // into the captured native BF4FE0 matrix, then apply global-X and
            // local-mesh-Z at their distinct boundaries.
            float c=(float)Math.cos(SourceProjectileOrientation.MODEL_Y_ROTATION),s=(float)Math.sin(SourceProjectileOrientation.MODEL_Y_ROTATION);
            var nativeMatrix=new float[16];for(int i=0;i<16;i++)nativeMatrix[i]=raw(r[10+i]);
            float[] extra={c,0,-s,0,0,1,0,0,s,0,c,0,0,0,0,1};
            var expected=new float[16];
            for(int row=0;row<4;row++)for(int col=0;col<4;col++) {
                double value=0;for(int k=0;k<4;k++)value+=(double)extra[row*4+k]*nativeMatrix[k*4+col];
                expected[row*4+col]=(float)(value*(col==0?-1:1)*(row==2?-1:1));
            }
            var f=actual.forward();var u=actual.secondary();
            assertArrayEquals(expected,SourceProjectileOrientation.sceneModelMatrix(
                    actual.right(),f,u,1),2E-6f,line);
            count++;
        }
        assertEquals(48,count);
    }
    @Test void delayedFlatteningYawSignAndClockMatchSixtyActualWholeDelayRows() throws Exception {
        int count=0,lastId=-1;String lastCw="";Vec3 direction=Vec3.ZERO;
        for(var line:nativeRows())if(line.startsWith("delay,")) {
            var r=line.split(",");int id=Integer.parseInt(r[2]),update=Integer.parseInt(r[3]);
            if(id!=lastId||!r[1].equals(lastCw)){direction=reflected(FORWARD[2]);lastId=id;lastCw=r[1];}
            Vec3 secondary=reflected(UP[2]);
            if(update>=2){var basis=SourceFangOrientation.delay(direction,id);direction=basis.forward();secondary=basis.secondary();}
            vector(direction,new Vec3(-raw(r[4]),raw(r[5]),raw(r[6])));vector(secondary,new Vec3(-raw(r[7]),raw(r[8]),raw(r[9])));
            assertEquals(update==0?27:-8,raw(r[10]));assertEquals(update<2?100:100-35*(update-1),raw(r[11]));
            assertEquals(update==0?0:1,Integer.parseInt(r[12]));assertEquals(update+1,Integer.parseInt(r[13]));assertEquals(update==4?1:0,Integer.parseInt(r[14]));count++;
        }
        assertEquals(60,count);
    }
    @Test void trackingPreservesBirthSecondaryWithoutOrthogonalizingOrWorldUp() {
        var up=new Vec3(.3,.8,-.1);var direction=new Vec3(.3,.4,.5);
        assertEquals(up,SourceFangOrientation.tracked(direction,up).secondary());
        assertEquals(direction,SourceFangOrientation.tracked(direction,up).forward());
    }
    @Test void turnApproachOvershootsRatherThanClampingAndTargetUpIsProjected() {
        var approach=SourceFangOrientation.approach(new Vec3(0,0,1),new Vec3(1,0,0),Math.toRadians(90),Math.toRadians(10),Math.toRadians(5));
        assertTrue(approach.forward().z()<0,"native accumulated 95 degrees is not snapped to desired 90");
        vector(approach.secondary(),new Vec3(0,-1,0));
        var low=SourceFangOrientation.approach(new Vec3(0,0,1),new Vec3(0,0,1),0,Math.toRadians(10),Math.toRadians(5));
        assertNull(low.secondary());assertEquals(-Math.toRadians(5),low.accumulatedRadians());
        var target=SourceFangOrientation.target(new Vec3(.3,.4,.8));
        assertEquals(0,target.forward().dot(target.secondary()),1E-12);assertEquals(1,target.secondary().length(),1E-12);
        assertEquals(Vec3.ZERO,SourceFangOrientation.target(new Vec3(0,1,0)).secondary());
    }
}
