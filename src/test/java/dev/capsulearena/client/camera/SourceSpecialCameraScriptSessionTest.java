package dev.capsulearena.client.camera;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceSpecialCameraScriptSessionTest {
    private static SourceSpecialCameraStateMachine.NormalProfile normal() {
        return new SourceSpecialCameraStateMachine.NormalProfile(100, 300, 40, 1);
    }

    @Test void unit10016SessionOwnsTimerCustomStateComboAndCameraWithoutStaticPerUnitCode() {
        var session = new SourceSpecialCameraScriptSession(
                43028, "ranged", normal(), true, false);
        for (int update = 0; update < 180; update++) {
            session.invokeSourceScript((id, size) -> 0, 0.0f);
            session.advanceCameraSourceUpdate();
        }
        assertTrue(session.sourceTimeMillis() >= 3000);
        assertTrue(session.combo() >= 1);
        assertFalse(session.lastSourceAction().isBlank());
        assertTrue(session.executedCameraPcs().contains(43));
        assertTrue(session.executedCameraPcs().contains(50));
        assertTrue(session.executedCameraPcs().contains(58));
    }

    @Test void absentWeaponOrRoleNeverBorrowsAnotherProgramsCamera() {
        assertThrows(IllegalArgumentException.class, () ->
                new SourceSpecialCameraScriptSession(-1, "ranged", normal(), true, false));
        assertThrows(IllegalArgumentException.class, () ->
                new SourceSpecialCameraScriptSession(43028, "melee", normal(), true, false));
    }

    @Test void unit10005MissingActionsRemainVoidScriptCalls() {
        var session = new SourceSpecialCameraScriptSession(
                43010, "ranged", normal(), true, false);
        int firstActionUpdate = -1;
        int secondActionUpdate = -1;
        int cameraNormalUpdate = -1;
        for (int update = 1; update <= 180; update++) {
            session.invokeSourceScript((id, size) -> 0, 0.0f);
            session.advanceCameraSourceUpdate();
            if (firstActionUpdate < 0
                    && "atk0_stay01".equals(session.lastSourceAction())) {
                firstActionUpdate = update;
            }
            if (secondActionUpdate < 0
                    && "atk0_stay02".equals(session.lastSourceAction())) {
                secondActionUpdate = update;
            }
            if (cameraNormalUpdate < 0 && session.executedCameraPcs().contains(268)) {
                cameraNormalUpdate = update;
            }
        }
        System.out.println("GMSC first=" + firstActionUpdate + " second="
                + secondActionUpdate + " combo=" + session.combo()
                + " normal=" + cameraNormalUpdate + " time="
                + session.sourceTimeMillis());
        assertEquals(31, firstActionUpdate);
        assertEquals(32, secondActionUpdate);
        assertEquals(48, cameraNormalUpdate);
        assertEquals(2, session.combo());
    }
}
