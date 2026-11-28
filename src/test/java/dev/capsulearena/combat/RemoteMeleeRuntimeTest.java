package dev.capsulearena.combat;

import dev.capsulearena.testsupport.OriginalNames;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RemoteMeleeRuntimeTest {
    @Test
    void nonLuaCompatibilityAdapterStillCyclesButDoesNotDescribeTheSourceLuaAction() {
        WeaponSourceProfile source = new WeaponSourceProfile(
                1, 2, 35, 3000, 0, 0, "", "", 0.0f,
                1.0f, 0, 2, 10, 0, 0, 0,
                0, 0, 1, 40.0f, 40.0f, 0.0f, "",
                "", "Fxrs\\0033.zfx", "sdrs\\0020.zsd", "",
                OriginalNames.rangedScriptFunction(14026, 42957), "", 2, OriginalNames.projectileInitFunction(14026, 42957), "",
                Map.of(), "", 1.0f, "", "", "",
                0.0f, 0, 0, 0, "", 0.0f,
                List.of("missile01", "missile02", "missile03"),
                "literal-script-complete", ProjectileSubWeaponProfile.UNRESOLVED,
                "source-literal-runtime-adapter-open");
        WeaponSlot slot = new WeaponSlot(
                WeaponType.RANGE_ALT, WeaponRank.C, 10.8f, 30.0f, 3, 10, 1,
                Map.of(), WeaponHitType.MELEE_PHYSICAL,
                WeaponDeliveryKind.REMOTE_MELEE, SpecialAttackFamily.NONE, 42957, source);
        RemoteMeleeRuntime runtime = new RemoteMeleeRuntime();

        assertEquals("missile01", runtime.beginLaunch(slot, 1));
        assertEquals("missile02", runtime.beginLaunch(slot, 2));
        assertEquals("missile03", runtime.beginLaunch(slot, 3));
        assertEquals("missile01", runtime.beginLaunch(slot, 4));
    }
}
