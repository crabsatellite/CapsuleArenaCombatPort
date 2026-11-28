package dev.capsulearena.movement;

import org.junit.jupiter.api.Test;
import static dev.capsulearena.movement.SourceJumpLanding.Outcome.*;
import static org.junit.jupiter.api.Assertions.*;

class SourceJumpLandingTest {
    private static final int WAIT = 0x01, RUN = 0x02, BOOST_START = 0x03, THRUST_END = 0x08, STOP = 0x09,
            TRANSFORM = 0x0A, HURT = 0x0B, KNOCKDOWN = 0x0C, KNOCK_UP = 0x0D, SUPER_BOOST = 0x0E,
            DEATH = 0x0F, TAG_WAIT = 0x10, APPEAR = 0x11, HIDE = 0x13, PORT_DASH = 0x14;

    @Test void moveContactFlagFollowsEachStateInit() {
        for (int state : new int[]{WAIT, RUN, STOP, SUPER_BOOST}) {
            assertEquals(Boolean.TRUE, SourceJumpLanding.moveContactFlag(state, 1), "unconditional 1 at " + state);
            assertEquals(Boolean.TRUE, SourceJumpLanding.moveContactFlag(state, 0));
        }
        for (int state = BOOST_START; state <= THRUST_END; state++) {
            assertEquals(Boolean.TRUE, SourceJumpLanding.moveContactFlag(state, 0));
            assertEquals(Boolean.FALSE, SourceJumpLanding.moveContactFlag(state, 1), "UnitSpec+0x131 == 1 at " + state);
            assertEquals(Boolean.TRUE, SourceJumpLanding.moveContactFlag(state, 2));
        }
        assertEquals(Boolean.FALSE, SourceJumpLanding.moveContactFlag(APPEAR, 1));
        assertEquals(Boolean.TRUE, SourceJumpLanding.moveContactFlag(HIDE, 0));
        for (int state : new int[]{TRANSFORM, KNOCKDOWN, KNOCK_UP})
            assertEquals(Boolean.FALSE, SourceJumpLanding.moveContactFlag(state, 0));
        for (int state : new int[]{0, HURT, DEATH, TAG_WAIT, PORT_DASH})
            assertNull(SourceJumpLanding.moveContactFlag(state, 0), "no exact writer at " + state);
    }

    @Test void releasedContactChecksTheFlagsBeforeTheMoveStateAndTerrain() {
        assertEquals(LANDING, SourceJumpLanding.releasedContact(true, true, WAIT, 0));
        assertEquals(LANDING, SourceJumpLanding.releasedContact(true, true, RUN, 0));
        assertEquals(LANDING, SourceJumpLanding.releasedContact(true, true, STOP, 0));
        for (int state = BOOST_START; state <= THRUST_END; state++)
            assertEquals(GROUND, SourceJumpLanding.releasedContact(true, true, state, 0));
        assertEquals(GROUND, SourceJumpLanding.releasedContact(true, true, TRANSFORM, 0x400), "Move state precedes terrain");
        assertEquals(STAY, SourceJumpLanding.releasedContact(true, true, WAIT, 0x400));
        assertEquals(LANDING, SourceJumpLanding.releasedContact(true, true, WAIT, 0x100), "only bit 0x400 is read");

        assertEquals(STAY, SourceJumpLanding.releasedContact(false, true, BOOST_START, 0));
        assertEquals(STAY, SourceJumpLanding.releasedContact(true, false, WAIT, 0));
        assertEquals(STAY, SourceJumpLanding.releasedContact(false, null, WAIT, null), "a known zero ends the call");
        assertEquals(STAY, SourceJumpLanding.releasedContact(null, false, WAIT, null));

        assertEquals(UNKNOWN, SourceJumpLanding.releasedContact(null, true, WAIT, 0));
        assertEquals(UNKNOWN, SourceJumpLanding.releasedContact(true, null, WAIT, 0));
        assertEquals(UNKNOWN, SourceJumpLanding.releasedContact(true, true, WAIT, null));
        assertEquals(UNKNOWN, SourceJumpLanding.releasedContact(true, true, PORT_DASH, 0), "no native Move state");
        assertEquals(UNKNOWN, SourceJumpLanding.releasedContact(true, true, 0, 0));
    }
}
