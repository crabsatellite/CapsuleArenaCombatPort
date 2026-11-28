package dev.capsulearena.hud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class ArenaBattleHudRenderPlanTest {
    @Test
    void importedWeaponIconsUseDeclaredResourceStems() {
        assertEquals("field_icon-normal", ArenaBattleHudRenderPlan.sourceTextureId("txrs/field_icon-normal.txr"));
        assertEquals("field_icon-selected", ArenaBattleHudRenderPlan.sourceTextureId("TXRS\\Field_Icon-Selected.TXR"));
        assertEquals("0958", ArenaBattleHudRenderPlan.sourceTextureId("Txrs\\0958.txr"));
        assertEquals("", ArenaBattleHudRenderPlan.sourceTextureId("txrs/%invalid.txr"));
    }

    @Test
    void weaponIconCommandAcceptsPackagedNamesAndRejectsResourcePaths() {
        assertEquals("field-icon", icon("field-icon").textureId());
        assertThrows(IllegalArgumentException.class, () -> icon("../field-icon"));
    }

    private static ArenaBattleHudRenderPlan.SourceTextureCommand icon(String name) {
        return new ArenaBattleHudRenderPlan.SourceTextureCommand("weapon-1-icon", name,
                0, 8, 128, 56, 0, 0, 128, 56, 128, 64, 0xFFFFFFFF, "fixture");
    }
}
