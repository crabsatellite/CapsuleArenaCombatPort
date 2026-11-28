package dev.capsulearena.client.camera;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceCameraProfilesTest {
    @Test void normalAndLargeChassisKeepDifferentLiteralCameraTriples() {
        assertEquals(new SourceOrbitCamera.Profile(260,-260,135),SourceCameraProfiles.require("10001"));
        assertEquals(new SourceOrbitCamera.Profile(500,-500,250),SourceCameraProfiles.require("10043"));
        assertThrows(IllegalArgumentException.class,()->SourceCameraProfiles.require("unknown-camera-form"));
    }
}
