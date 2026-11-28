package dev.combatcontent.protocol;

import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class WeaponProtocolTest {
    private Path example() { return Path.of("examples/weapon-training"); }
    @Test void authoredWeaponOnlyPackLoadsAndRoundTripsWithoutModelOrAction() throws Exception {
        var pack=FolderPack.load(example());var weapon=pack.weapons().get(new ContentId("example:training_blaster"));
        assertNotNull(weapon);assertEquals(weapon,WeaponDocument.decode(weapon.encode()));assertEquals(12,weapon.capacity());
        assertEquals(2,weapon.recovery().updatesPerStep());assertEquals(7.5f,weapon.damage());
        assertTrue(pack.models().isEmpty());assertTrue(pack.actions().isEmpty());
        assertThrows(UnsupportedOperationException.class,()->pack.weapons().clear());
    }
    @Test void unknownFieldsShapesEnumsAndNonfiniteOrNegativeParametersFailClosed() throws Exception {
        String text=Files.readString(example().resolve("training.cweapon.json"));
        for(var pair:new String[][]{{"\"version\": 1","\"version\": 2"},{"\"capacity\": 12","\"capacity\": -1"},
                {"\"damage\": 7.5","\"damage\": \"7.5\""},{"\"secondsPerStep\": 0.05","\"secondsPerStep\": 0"},
                {"\"chainLength\": 1","\"chainLength\": 0"},{"\"updatesPerStep\": 2","\"updatesPerStep\": 1025"},
                {"\"PER_ROUND\"","\"FILL_SOMEHOW\""},{"\"KEEP\"","\"CLEAR\", \"script\": \"ignored\""},
                {"\"damage\": 7.5","\"damage\": 7.5, \"damage\": 9"}}) {
            assertTrue(text.contains(pair[0]));assertThrows(IllegalArgumentException.class,()->WeaponDocument.decode(text.replace(pair[0],pair[1]).getBytes(StandardCharsets.UTF_8)));
        }
        assertThrows(IllegalArgumentException.class,()->new WeaponDocument.Recovery(WeaponDocument.RecoveryMode.PER_ROUND,0,1,WeaponDocument.Overflow.CARRY,WeaponDocument.Full.CLEAR));
        assertThrows(IllegalArgumentException.class,()->new WeaponDocument.Recovery(WeaponDocument.RecoveryMode.NONE,1,1,WeaponDocument.Overflow.DISCARD,WeaponDocument.Full.KEEP));
        assertThrows(IllegalArgumentException.class,()->new WeaponDocument(new ContentId("example:bad"),Float.NaN,1,1,.05,1,1,WeaponDocument.Recovery.none()));
    }
}
