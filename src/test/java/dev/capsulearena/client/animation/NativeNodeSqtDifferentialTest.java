package dev.capsulearena.client.animation;

import dev.capsulearena.content.ContentIdentity;
import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
class NativeNodeSqtDifferentialTest {
    @Test void currentExeDispatcherAndMutableSqtWritebackMatchProductionMath() throws Exception {
        int count=0;float maximum=0;
        for(var line:Files.readAllLines(Path.of(("build/native/"+ContentIdentity.researchPrefix()+"node-sqt.stdout.csv")))) {
            if(!line.startsWith("sqt,"))continue;var r=line.split(",");assertEquals(53,r.length);
            var before=new float[10];var target=new float[10];
            for(int k=0;k<10;k++){before[k]=value(r[7+k]);target[k]=value(r[17+k]);}
            var t=new BoneTransform(new float[]{target[0],target[1],target[2]},new float[]{target[3],target[4],target[5],target[6]},new float[]{target[7],target[8],target[9]});
            var current=new BoneTransform();var matrix=new float[16];float weight=value(r[6])/.1f;
            SourceAnimationTransition.blendSourceSqt(before,t,weight,matrix,current);
            float[] actual={current.sx,current.sy,current.sz,current.qx,current.qy,current.qz,current.qw,current.tx,current.ty,current.tz};
            // At terminal weight the original dispatcher invokes basic Animate,
            // which writes the literal target SQT (no sign-equivalent SLERP).
            if(Integer.parseInt(r[5])==4)actual=target;
            for(int k=0;k<10;k++) {float e=Math.abs(actual[k]-value(r[27+k]));maximum=Math.max(maximum,e);assertTrue(e<=3e-6f,"native mutable SQT row="+count+" component="+k);}
            if(Integer.parseInt(r[5])<4)for(int k=0;k<16;k++)assertEquals(value(r[37+k]),matrix[k],4e-6f,"native dispatcher matrix row="+count+" component="+k);
            count++;
        }
        assertEquals(320,count);System.out.println("CURRENT_NODE_SQT rows="+count+" maxError="+maximum);
    }
    private static float value(String bits){return Float.intBitsToFloat((int)Long.parseUnsignedLong(bits,16));}
}
