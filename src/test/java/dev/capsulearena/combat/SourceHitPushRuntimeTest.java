package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;

import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceHitPushRuntimeTest {
    @Test void entireNativeGetterGridIncludesGuardNpcRealKindsAndSignedWord() throws Exception {
        int rows=0;
        for (String line:Files.readAllLines(Path.of((ContentIdentity.researchPrefix()+"map/native-movement/hit-push.csv")))) {
            var c=line.split(",");if(!c[0].equals("push"))continue;
            boolean npc=c[2].equals("CNPC")||c[2].equals("CTurret");
            float actual=SourceHitPushRuntime.sourceUnitsPerUpdate(Integer.parseInt(c[3]),Integer.parseInt(c[5]),true,npc,Integer.parseInt(c[4])!=0);
            assertEquals(Integer.parseInt(c[7]),actual,line); rows++;
        }
        assertEquals(840,rows);
    }
    @Test void scaleIsVelocityThreeSubstepsOverTheSameFortyUnitWorldBoundary() {
        assertEquals(.15f,SourceHitPushRuntime.minecraftVelocity(2,1,true,false,false),1e-7);
        assertEquals(0,SourceHitPushRuntime.minecraftVelocity(0,2,true,false,false));
        assertEquals(.6f,SourceHitPushRuntime.minecraftVelocity(2,1,true,false,true),1e-7);
        assertEquals(.15f,SourceHitPushRuntime.minecraftVelocity(2,1,true,true,true),1e-7);
        assertEquals(0,SourceHitPushRuntime.minecraftVelocity(2,1,false,false,false));
        assertEquals(-.075f,SourceHitPushRuntime.minecraftVelocity(65535,1,true,false,false),1e-7);
    }
    @Test void rawWordCannotBecomeGuessClampOrThousandthScale() throws Exception {
        assertThrows(IllegalArgumentException.class,()->SourceHitPushRuntime.sourceUnitsPerUpdate(-1,1,true,false,false));
        assertThrows(IllegalArgumentException.class,()->SourceHitPushRuntime.sourceUnitsPerUpdate(65536,1,true,false,false));
        String source=Files.readString(Path.of("src/main/java/dev/capsulearena/entity/UnitEntity.java"));
        assertFalse(source.contains("knockbackRaw * 0.001f"));
        assertFalse(source.contains("knockbackRaw * .001f"));
        assertFalse(source.contains("contacts.add(new CombatHit(target, finalDamage, knockbackDirectionTo(target), 0.45f"));
        assertTrue(source.contains("movementFSM.getReactionClock().profile().action().equals(\"knockdown_back\")"));
    }
}
