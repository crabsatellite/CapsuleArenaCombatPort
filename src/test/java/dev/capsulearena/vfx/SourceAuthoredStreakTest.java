package dev.capsulearena.vfx;

import dev.capsulearena.content.ContentIdentity;
import com.google.gson.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceAuthoredStreakTest {
    private float[] matrix(JsonObject c,String key){var a=c.getAsJsonArray(key);float[] f=new float[16];for(int i=0;i<16;i++)f[i]=a.get(i).getAsFloat();return f;}
    @Test void actualAuthoredSizeDoesNotAcquireAnInventedClampAcrossOriginal192Cases()throws Exception {
        var d=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"authored-streak.json")))).getAsJsonObject();int count=0;
        for(var f:d.getAsJsonArray("native"))for(var value:f.getAsJsonObject().getAsJsonArray("samples")){
            var c=value.getAsJsonObject();var pos=c.getAsJsonArray("position");var p=new SourceSpriteGeometry.V(pos.get(0).getAsFloat(),pos.get(1).getAsFloat(),pos.get(2).getAsFloat());
            var input=new SourceSpriteGeometry.Input(0,0,2,matrix(c,"world"),matrix(c,"view"),p,p.subtract(new SourceSpriteGeometry.V(0,1,0)),new SourceSpriteGeometry.V(250,.5f,100),SourceSpriteGeometry.V.ZERO,SourceSpriteGeometry.V.ZERO,false,0,0,0,1,0,1,1,0,0,false,new float[0],false,0xffffffff);
            var q=SourceSpriteGeometry.build(input).vertices();var expected=c.getAsJsonArray("vertices");
            for(int i=0;i<4;i++){var e=expected.get(i).getAsJsonArray();assertEquals(e.get(0).getAsFloat(),q[i].position().x(),3e-4);assertEquals(e.get(1).getAsFloat(),q[i].position().y(),3e-4);assertEquals(e.get(2).getAsFloat(),q[i].position().z(),3e-4);}count++;
        }
        assertEquals(192,count);assertFalse(d.get("originalClientExecuted").getAsBoolean());assertFalse(d.get("originalParity").getAsBoolean());
    }
}
