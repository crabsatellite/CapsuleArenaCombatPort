package dev.capsulearena.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

class SourceEngineResourcesTest {
    @Test
    void rolesAreReadByGroup() {
        var table = EngineResourcesFixture.TABLE;
        assertEquals("sounds/acquired.zsd", table.sound("acquired"));
        assertEquals("effects/dive.zfx", table.effect("dive"));
        assertEquals("models/standard.mod", table.model("standardFallbackMissile"));
        assertEquals("textures/atlas.txr", table.texture("gridHudAtlas"));
        assertEquals("player", table.textureId("playerInfoAtlas"));
        assertEquals(new SourceEngineResources.Size(1024, 512), table.textureSize("playerInfoAtlas"));
        assertEquals("respawn", table.panelId("respawnPanel"));
        assertEquals("0547", SourceEngineResources.id("uirs\\0547.uir"));
        assertEquals("1536", SourceEngineResources.id("txrs/1536.txr"));
        assertEquals(100, table.skillActivationAlternateFirst());
        assertEquals(199, table.skillActivationAlternateLast());
    }

    @Test
    void aMissingRoleABlankPathOrAnotherSchemaIsRefused() {
        assertThrows(IllegalStateException.class, () -> EngineResourcesFixture.TABLE.effect("unknown"));
        assertThrows(IllegalStateException.class, () -> SourceEngineResources.parse(JsonParser.parseString(
                EngineResourcesFixture.JSON.replace("effects/dive.zfx", "")).getAsJsonObject()));
        assertThrows(IllegalStateException.class, () -> SourceEngineResources.parse(JsonParser.parseString(
                EngineResourcesFixture.JSON.replace("\"schemaVersion\": 2", "\"schemaVersion\": 1")).getAsJsonObject()));
        assertThrows(IllegalStateException.class, () -> SourceEngineResources.parse(JsonParser.parseString(
                EngineResourcesFixture.JSON.replace("\"textures/health.txr\": [1024, 1024]", "\"textures/other.txr\": [1, 1]"))
                .getAsJsonObject()));
        assertThrows(IllegalStateException.class, () -> EngineResourcesFixture.TABLE.panel("unknown"));
    }
}
