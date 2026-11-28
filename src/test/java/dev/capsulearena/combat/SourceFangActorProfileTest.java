package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SourceFangActorProfileTest {
    @Test
    void preservesCurrentClient0238To0240ActorJoin() {
        Map<Integer, SourceFangActorProfile> profiles = SourceFangActorProfile.all();

        assertEquals(18, profiles.size());
        assertProfile(profiles.get(42898), 198073, 35, "mdrs\\3975.mod", 90, 4);
        assertProfile(profiles.get(42957), 198082, 35, "mdrs\\5170.mod", 90, 4);
        assertProfile(profiles.get(42970), 198085, 35, "mdrs\\5169.mod", 90, 4);
        assertProfile(profiles.get(45345), 198061, 35, "mdrs\\4833.mod", 60, 4);
        assertProfile(profiles.get(45390), 198076, 35, "mdrs\\5101.mod", 60, 4);
        assertProfile(profiles.get(45419), 198081, 40, "mdrs\\5444.mod", 90, 2);
        assertProfile(profiles.get(45513), 198090, 35, "mdrs\\5101.mod", 60, 4);
        assertProfile(profiles.get(45516), 198091, 40, "mdrs\\5798.mod", 60, 4);
        assertEquals(2500, profiles.get(45574).rangeRaw());
        assertEquals(2, profiles.get(45574).attackLimit());
        assertEquals("mdrs\\6552.mod", profiles.get(28753).modelPath());
        assertEquals("mdrs\\6417.mod", profiles.get(28744).modelPath());
        org.junit.jupiter.api.Assertions.assertFalse(profiles.get(28744).hasRecoveredInitializer());
        org.junit.jupiter.api.Assertions.assertTrue(profiles.get(45516).hasRecoveredInitializer());
        assertNull(SourceFangActorProfile.forWeapon(40001));
    }

    private static void assertProfile(
            SourceFangActorProfile profile, int actorId, int speedRateRaw,
            String modelPath, int contactLimit, int attackLimit) {
        assertEquals(actorId, profile.actorRecordId());
        assertEquals(speedRateRaw, profile.speedRateRaw());
        assertEquals(2700, profile.rangeRaw());
        assertEquals(modelPath, profile.modelPath());
        assertEquals(contactLimit, profile.contactLimit());
        assertEquals(attackLimit, profile.attackLimit());
        assertEquals(3, profile.actorTypeRaw());
    }
}
