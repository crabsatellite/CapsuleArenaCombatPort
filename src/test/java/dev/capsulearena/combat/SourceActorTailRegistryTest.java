package dev.capsulearena.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceActorTailRegistryTest {
    @Test
    void parsesFractionalAndWholeWidthsFromActorTailTable() {
        var map = SourceActorTailRegistry.parse("""
                {
                  "schemaVersion": 1,
                  "profiles": {
                    "198001": {
                      "actorRecordId": 198001,
                      "widthRaw": 10.0,
                      "interpolationDistanceRaw": 10.0,
                      "centerColorArgb": 16772966,
                      "edgeColorArgb": -553652273,
                      "texturePath": "Txrs\\\\9001.txr",
                      "alphaDecayPerRender": 0.9300000071525574,
                      "blendModeRaw": 7
                    },
                    "198121": {
                      "actorRecordId": 198121,
                      "widthRaw": 0.1,
                      "interpolationDistanceRaw": 10.0,
                      "centerColorArgb": 16772966,
                      "edgeColorArgb": -553652273,
                      "texturePath": "Txrs\\\\9001.txr",
                      "alphaDecayPerRender": 0.9300000071525574,
                      "blendModeRaw": 7
                    },
                    "198999": {
                      "actorRecordId": 198999,
                      "widthRaw": 0.0,
                      "interpolationDistanceRaw": 10.0,
                      "centerColorArgb": 16772966,
                      "edgeColorArgb": -553652273,
                      "texturePath": "",
                      "alphaDecayPerRender": 0.93,
                      "blendModeRaw": 7
                    }
                  }
                }
                """);
        var funnel = map.get(198001);
        assertTrue(funnel.enabled());
        assertEquals(10.0f, funnel.widthRaw(), 1e-6f);
        assertEquals(0.25f, funnel.widthBlocks(), 1e-6f);
        assertEquals("Txrs\\9001.txr", funnel.texturePath());
        assertEquals(7, funnel.blendModeRaw());

        var thin = map.get(198121);
        assertTrue(thin.enabled());
        assertEquals(0.1f, thin.widthRaw(), 1e-6f);
        assertEquals(0.0025f, thin.widthBlocks(), 1e-6f);

        assertFalse(map.get(198999).enabled());
    }
}
