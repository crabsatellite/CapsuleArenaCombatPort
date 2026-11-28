package dev.capsulearena.combat;

import dev.capsulearena.content.ContentIdentity;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class SourceNamedMissileProfileTest {
    @Test void rendererNeverUsesCItemDestructionSoundAsNamedMissileContact() throws Exception {
        String renderer=java.nio.file.Files.readString(java.nio.file.Path.of(
                "src/main/java/dev/capsulearena/client/renderer/ArenaProjectileRenderer.java"));
        assertFalse(renderer.contains(".sfx.0196"));
    }
    @Test void namedWeaponsUseActualFactoryNotTheirName() {
        assertEquals(24,SourceNamedMissileProfile.all().size());
        assertEquals(23,SourceNamedMissileProfile.all().values().stream().filter(SourceNamedMissileProfile::homing).count());
        for(int id:new int[]{45002,45038}) {
            var p=SourceNamedMissileProfile.forWeapon(id);assertEquals(2,p.projectileInitRaw());assertEquals(0x19,p.factoryType());assertTrue(p.homing());
        }
    }
    @Test void chainAnchorDoesNotBecomeHomingFromLuaName() {
        var p=SourceNamedMissileProfile.forWeapon(28783);
        assertEquals(0,p.projectileInitRaw());assertEquals(0x15,p.factoryType());assertFalse(p.homing());
    }
}
