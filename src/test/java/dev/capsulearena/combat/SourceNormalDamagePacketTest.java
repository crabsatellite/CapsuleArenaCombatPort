package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class SourceNormalDamagePacketTest {
    private static float raw(String s){return Float.intBitsToFloat((int)Long.parseUnsignedLong(s,16));}
    @Test void completeNativePacketAndJoinedTargetRowsMatchTheirActualPrecision() throws Exception {
        var lines=Files.readAllLines(Path.of(("build/native/"+ContentIdentity.researchPrefix()+"normal-damage-packet.stdout.csv")));
        assertEquals("complete,rows=14976",lines.getLast());int count=0;
        var resistance=new SourceUnitSkillModifier.Resolved(.7f,.8f,.9f,.7f,.6f,.85f,1);
        for(var line:lines) {
            if(!line.startsWith("packet,")&&!line.startsWith("joined,"))continue;
            var r=line.split(",");var precision=r[1].equals("007F")?SourceNormalDamagePacket.Precision.D3D24:SourceNormalDamagePacket.Precision.REFERENCE53;
            int target=Integer.parseInt(r[3+1]);boolean npc=Integer.parseInt(r[2])!=0,max=Integer.parseInt(r[3])!=0;
            int rand=Integer.parseInt(r[5]),mode=Integer.parseInt(r[6]);float scale=raw(r[7]);
            if(r[0].equals("joined")) {
                float basis=(float)target*.98f+17f;
                assertEquals(Float.floatToRawIntBits(basis),Float.floatToRawIntBits(raw(r[12])),"raw693F request basis "+line);
                float calculated=SourceNormalDamagePacket.targetFloat(basis,185,145,.9f,resistance,3,2,45,precision);
                assertEquals(Float.floatToRawIntBits(raw(r[18])),Float.floatToRawIntBits(calculated),"joined original target "+line);
                target=(int)calculated;
            }
            float scalar=max?1.15f:SourceAttackRandom.scalarFromRaw(rand);
            assertEquals(Float.floatToRawIntBits(raw(r[9])),Float.floatToRawIntBits(scalar),"actual scalar "+line);
            assertEquals(Integer.parseInt(r[8]),SourceNormalDamagePacket.finish(target,scalar,scale,mode,1,npc,precision),line);
            assertEquals(1,Integer.parseInt(r[10]));assertEquals(1,Integer.parseInt(r[11]));assertEquals(185,Integer.parseInt(r[13]));
            assertEquals(45,Integer.parseInt(r[17]));count++;
        }
        assertEquals(14976,count);
    }
    @Test void nativeMinimumAndCompletedProductFenceAreNotIntermediateFloors() {
        var p=SourceNormalDamagePacket.Precision.D3D24;
        assertEquals(10,SourceNormalDamagePacket.finish(0,.9f,1,0,1,false,p));
        assertEquals(900,SourceNormalDamagePacket.finish(1000,.9f,1,0,1,false,p));
        assertEquals(899,SourceNormalDamagePacket.finish(1000,.9f,1,0,1,false,SourceNormalDamagePacket.Precision.REFERENCE53));
        assertEquals(18,SourceNormalDamagePacket.finish(10,.9f,1,2,1,false,p));
        assertEquals(10,SourceRangedMultiPacket.finish(0,.9f,1,1));
    }
}
