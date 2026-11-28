package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import com.google.gson.JsonParser;
import static org.junit.jupiter.api.Assertions.*;

class SourceRangedMultiPacketTest {
    @Test void all32400OriginalTargetMathRowsMatchBeforeRandom()throws Exception {
        var metadata=JsonParser.parseString(Files.readString(Path.of((ContentIdentity.researchPrefix()+"map/"+ContentIdentity.researchPrefix()+"multi-damage-core.json")))).getAsJsonObject();
        var path=Path.of(("build/native/"+ContentIdentity.researchPrefix()+"multi-damage-core.stdout.csv"));
        assertEquals(metadata.get("stdoutSha256").getAsString(),java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
        float[][] p={{1,1,1,1,1,1},{.55f,.8f,.85f,.9f,.7f,.6f},{2,1.2f,1.1f,.8f,.85f,1.05f}};
        int count=0;for(String line:Files.readAllLines(path)) {
            if(!line.startsWith("core,"))continue;var row=line.split(",");int diff=Integer.parseInt(row[2]),role=Integer.parseInt(row[3]),hit=Integer.parseInt(row[4]),range=Integer.parseInt(row[5]);
            var f=p[Integer.parseInt(row[6])];var r=new SourceUnitSkillModifier.Resolved(f[0],f[1],f[3],f[4],f[5],f[2],1);
            float result=SourceRangedMultiPacket.targetFloat(Integer.parseInt(row[8]),diff>=0?diff:0,diff<0?-diff:0,
                    role>=1&&role<=3?.9f:1,r,hit,range,Integer.parseInt(row[7]));
            assertEquals((int)Long.parseLong(row[9],16),Float.floatToRawIntBits(result),line);count++;
        }
        assertEquals(32400,count);
    }
    @Test void all10560OriginalPercentageRowsMatchPacketAndUnsignedSemantics()throws Exception {
        int count=0;for(String line:Files.readAllLines(Path.of(("build/native/"+ContentIdentity.researchPrefix()+"multi-percentage.stdout.csv")))) {
            if(!line.startsWith("percentage,"))continue;var row=line.split(",");int packet=(int)Long.parseLong(row[7]);
            int result=SourceRangedMultiPacket.reported(packet,Integer.parseInt(row[2])==1,Integer.parseInt(row[3]),
                    Integer.parseInt(row[4]),Integer.parseInt(row[5]),Integer.parseInt(row[6]));
            assertEquals(Long.parseLong(row[8]),Integer.toUnsignedLong(result),line);count++;
        }assertEquals(10560,count);
    }
    @Test void sourceCapAndBeforeRandomIntegerFenceAreNotTheOldScalarFirstMath() {
        var r=SourceUnitSkillModifier.resolveSelected(java.util.List.of());
        assertEquals(1000,SourceRangedMultiPacket.targetFloat(1000,255,185,1,r,3,2,0));
        assertEquals(1248,SourceRangedMultiPacket.finish(1000.99f,.999f,1.25f,1));
        assertEquals(10000,SourceRangedMultiPacket.finish(50000,1.15f,2,1));
        assertEquals(10,SourceRangedMultiPacket.finish(-100,.9f,1,1));
    }
    @Test void reflectedBeamResistanceAndShieldPercentageChooseCarryIndependently() {
        assertEquals(0,SourceRangedMultiPacket.carry(0,900,1,900,false));
        assertEquals(900,SourceRangedMultiPacket.carry(0,900,.5f,900,false));
        assertEquals(585,SourceRangedMultiPacket.reported(900,true,3,85,0,20));
        assertEquals(585,SourceRangedMultiPacket.carry(0,900,1,585,true));
        assertEquals(900,SourceRangedMultiPacket.reported(900,true,3,20,0,20)); //zero->100, not zero.
    }
}
